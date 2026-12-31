/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.nip17Dm

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verifyId
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapTemplateConversion
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.mapNotNullAsync
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class NIP17Factory {
    data class Result(
        val msg: Event,
        val wraps: List<GiftWrapEvent>,
    )

    /** A seal encrypted to one recipient, waiting to be gift-wrapped. */
    data class AddressedSeal(
        val recipient: HexKey,
        val seal: Event,
    )

    data class SealsForWrapping(
        val seals: List<AddressedSeal>,
        val expirationDelta: Long?,
    )

    /**
     * Phase one of a split wrap build: signs one seal per recipient using
     * [signer], each dated at random up to two days in the past (NIP-17).
     * This is the only step that talks to the user's signer (external
     * signers must prompt in the user's interaction context);
     * the remaining wrap step ([wrapSeal]) is pure local CPU work that can
     * run on a background mining worker.
     */
    suspend fun createSeals(
        event: Event,
        to: Set<HexKey>,
        signer: NostrSigner,
    ): SealsForWrapping {
        val innerExpDelta = expirationDelta(event)

        val bunkerLimiter = if (signer is NostrSignerRemote) Semaphore(BUNKER_PARALLELISM) else null

        val seals =
            mapNotNullAsync(to.toList()) { next ->
                val build: suspend () -> AddressedSeal = {
                    AddressedSeal(
                        recipient = next,
                        seal =
                            SealEvent.create(
                                event = event,
                                encryptTo = next,
                                expirationDelta = innerExpDelta,
                                signer = signer,
                                createdAt = TimeUtils.randomWithTwoDays(),
                            ),
                    )
                }
                bunkerLimiter?.withPermit { build() } ?: build()
            }

        return SealsForWrapping(seals, innerExpDelta)
    }

    /**
     * Phase two: wraps one pre-signed seal in its ephemeral-key envelope.
     * Local-only — no user signer involved. [templateConversion] is the
     * pre-sign hook on the wrap template (e.g. NIP-13 mining); see
     * [GiftWrapTemplateConversion].
     */
    fun wrapSeal(
        addressed: AddressedSeal,
        expirationDelta: Long?,
        recipientRelayHint: NormalizedRelayUrl? = null,
        templateConversion: GiftWrapTemplateConversion = { template, _ -> template },
    ): GiftWrapEvent =
        GiftWrapEvent.create(
            event = addressed.seal,
            recipientPubKey = addressed.recipient,
            expirationDelta = expirationDelta,
            recipientRelayHint = recipientRelayHint,
            templateConversion = templateConversion,
        )

    /**
     * Build one NIP-59 gift wrap per recipient.
     *
     * Only the rumor carries the real send time: each seal and each gift wrap gets its own
     * `created_at`, randomized up to two days in the past, as NIP-17 asks.
     *
     * The rumor (kind 14) `created_at` is implicitly shared across all wraps
     * because [event] is signed once by the caller before the per-recipient
     * loop runs — every seal encodes the same rumor `id`. This anchors
     * cross-recipient dedupe + reaction/receipt targeting on group sends.
     *
     * Per NIP-17, the gift wrap's `p` tag MAY carry the recipient's primary
     * DM inbox relay as a hint. Pass [recipientRelayHints] to surface those;
     * the default `{ null }` lambda preserves the historical 2-element tag
     * shape for every recipient.
     *
     * When [signer] is a [NostrSignerRemote] (NIP-46 bunker), seal building
     * is rate-limited to [BUNKER_PARALLELISM] concurrent operations. Each
     * seal needs `nip44_encrypt` + `sign` round-trips against the bunker; a
     * 5-recipient group otherwise launches 10 concurrent in-flight RPCs and
     * saturates the bunker socket. Local signers (NostrSignerInternal,
     * NostrSignerSync) run fully parallel — no semaphore overhead.
     *
     * The proper fix is the batched `nip44_get_conversation_keys` NIP-46
     * RPC (separate plan); this is the interim throttle until that lands.
     */
    private suspend fun createWraps(
        event: Event,
        to: Set<HexKey>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template, _ -> template },
    ): List<GiftWrapEvent> {
        val innerExpDelta = expirationDelta(event)

        val bunkerLimiter = if (signer is NostrSignerRemote) Semaphore(BUNKER_PARALLELISM) else null

        return mapNotNullAsync(
            to.toList(),
        ) { next ->
            val build: suspend () -> GiftWrapEvent = {
                GiftWrapEvent.create(
                    event =
                        SealEvent.create(
                            event = event,
                            encryptTo = next,
                            expirationDelta = innerExpDelta,
                            signer = signer,
                            createdAt = TimeUtils.randomWithTwoDays(),
                        ),
                    recipientPubKey = next,
                    expirationDelta = innerExpDelta,
                    recipientRelayHint = recipientRelayHints(next),
                    templateConversion = wrapTemplateConversion,
                )
            }
            bunkerLimiter?.withPermit { build() } ?: build()
        }
    }

    /**
     * How long the seal and the wrap should outlive [event]'s creation, from its own `expiration`.
     * Null for an order message: a payment request's `expiration` is when it stops being payable,
     * not when relays should drop the record of it before the buyer ever reads it.
     */
    private fun expirationDelta(event: Event): Long? =
        if (event is OrderMessageEvent) {
            null
        } else {
            event.expiration()?.let { if (it > event.createdAt) it - event.createdAt else null }
        }

    companion object {
        /**
         * Max concurrent in-flight NIP-46 RPCs when building wraps via a
         * remote signer. Empirically a sweet spot — covers parallelism
         * speedup for 2–4 recipient sends without saturating typical
         * bunker apps (Amber, Keychat) that serialize requests
         * internally past ~10 in-flight.
         */
        const val BUNKER_PARALLELISM = 4
    }

    suspend fun createMessageNIP17(
        template: EventTemplate<ChatMessageEvent>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result {
        val senderMessage = signer.sign(template)
        val wraps = createWraps(senderMessage, senderMessage.groupMembers(), signer, recipientRelayHints, wrapTemplateConversion)
        return Result(
            msg = senderMessage,
            wraps = wraps,
        )
    }

    /**
     * Gift-wraps [rumor], the unsigned kind-14 message `RumorAssembler.assembleRumor(signer,
     * template)` builds, to every member of its group. Unlike [createMessageNIP17], nothing is
     * signed but the seals: the caller knows the id the recipients will see before any signer
     * call, so it can show the message at once, and a remote signer is asked one round trip less.
     */
    suspend fun wrapMessageNIP17(
        rumor: ChatMessageEvent,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result =
        Result(
            msg = rumor,
            wraps = createWraps(checkedRumor(rumor, signer), rumor.groupMembers(), signer, recipientRelayHints, wrapTemplateConversion),
        )

    /** [wrapMessageNIP17] for an encrypted file header (kind 15). */
    suspend fun wrapEncryptedFileNIP17(
        rumor: ChatMessageEncryptedFileHeaderEvent,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result =
        Result(
            msg = rumor,
            wraps = createWraps(checkedRumor(rumor, signer), rumor.groupMembers(), signer, recipientRelayHints, wrapTemplateConversion),
        )

    /**
     * Seals and gift-wraps an Open Markets order message (`nip99Classifieds/orders/`: an order, a
     * payment request, a status, a shipping update or a receipt) to its one recipient and to the
     * sender. Nothing is signed but the seals: kinds 16 and 17 are orders only as unsigned rumors, so
     * a signature would turn the message into a repost or a reaction. [Result.msg] is the rumor.
     *
     * @throws IllegalArgumentException when the template is not an order message to exactly one user.
     */
    suspend fun <T : OrderMessageEvent> createOrderNIP17(
        template: EventTemplate<T>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result {
        val rumor: Event = RumorAssembler.assembleRumor(signer.pubKey, template.createdAt, template.kind, signer.finalTags(template.tags), template.content)
        require(rumor is OrderMessageEvent) { "Not an order message: kind ${template.kind}" }
        return wrapOrderNIP17(rumor, signer, recipientRelayHints, wrapTemplateConversion)
    }

    /** [createOrderNIP17] for a [rumor] already assembled, so a client can show it under its final id first. */
    suspend fun wrapOrderNIP17(
        rumor: OrderMessageEvent,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result {
        // An order holds a home address and spendable proofs: it goes to one user, never to a group.
        requireNotNull(rumor.recipient()) { "An order message goes to exactly one user" }
        return Result(
            msg = rumor,
            wraps = createWraps(checkedRumor(rumor, signer), rumor.groupMembers(), signer, recipientRelayHints, wrapTemplateConversion),
        )
    }

    /** A rumor sealed by another key, or whose id is not its hash, would not reach anyone as itself. */
    private fun <T : Event> checkedRumor(
        rumor: T,
        signer: NostrSigner,
    ): T {
        require(rumor.pubKey == signer.pubKey) { "The rumor is by ${rumor.pubKey}, not the signer ${signer.pubKey}" }
        require(rumor.verifyId()) { "The rumor's id ${rumor.id} is not its hash" }
        return rumor
    }

    /**
     * Gift-wraps a kind-1 note (a private reply or private post for the
     * public feed) instead of publishing it. Recipients are exactly the
     * p-tags carried by the template, plus the sender's self-copy. The
     * signed inner event never leaves the device — only its unsigned rumor
     * form travels inside the seals.
     */
    suspend fun createNoteNIP17(
        template: EventTemplate<TextNoteEvent>,
        signer: NostrSigner,
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result {
        val senderNote = signer.sign(template)
        val wraps =
            createWraps(
                senderNote,
                senderNote.mentionKeys().plus(signer.pubKey).toSet(),
                signer,
                wrapTemplateConversion = wrapTemplateConversion,
            )
        return Result(
            msg = senderNote,
            wraps = wraps,
        )
    }

    suspend fun createEncryptedFileNIP17(
        template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
        wrapTemplateConversion: GiftWrapTemplateConversion = { template2, _ -> template2 },
    ): Result {
        val senderMessage = signer.sign(template)
        val wraps = createWraps(senderMessage, senderMessage.groupMembers(), signer, recipientRelayHints, wrapTemplateConversion)

        return Result(
            msg = senderMessage,
            wraps = wraps,
        )
    }

    /**
     * Gift-wraps a NIP-09 deletion request that retracts rumor-only events
     * (private reactions/replies). The deletion must reach the same
     * participants the retracted rumor was wrapped to — published publicly
     * it would e-tag the private rumor id onto public relays.
     */
    suspend fun createDeletionNIP17(
        template: EventTemplate<DeletionRequestEvent>,
        to: List<HexKey>,
        signer: NostrSigner,
    ): Result {
        val deletion = signer.sign(template)
        val wraps = createWraps(deletion, to.plus(signer.pubKey).toSet(), signer)
        return Result(
            msg = deletion,
            wraps = wraps,
        )
    }

    suspend fun createReactionWithinGroup(
        content: String,
        originalNote: EventHintBundle<Event>,
        to: List<HexKey>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
    ): Result {
        val senderPublicKey = signer.pubKey
        val template = ReactionEvent.build(content, originalNote)

        val senderReaction = signer.sign(template)
        val wraps = createWraps(senderReaction, to.plus(senderPublicKey).toSet(), signer, recipientRelayHints)
        return Result(
            msg = senderReaction,
            wraps = wraps,
        )
    }

    suspend fun createReactionWithinGroup(
        emojiUrl: EmojiUrlTag,
        originalNote: EventHintBundle<Event>,
        to: List<HexKey>,
        signer: NostrSigner,
        recipientRelayHints: (HexKey) -> NormalizedRelayUrl? = { null },
    ): Result {
        val senderPublicKey = signer.pubKey
        val template = ReactionEvent.build(emojiUrl, originalNote)

        val senderReaction = signer.sign(template)
        val wraps = createWraps(senderReaction, to.plus(senderPublicKey).toSet(), signer, recipientRelayHints)

        return Result(
            msg = senderReaction,
            wraps = wraps,
        )
    }
}
