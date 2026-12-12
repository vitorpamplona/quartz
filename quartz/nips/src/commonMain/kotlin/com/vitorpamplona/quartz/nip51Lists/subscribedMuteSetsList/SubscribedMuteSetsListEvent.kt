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
package com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.diff.DiffableEvent
import com.vitorpamplona.quartz.nip01Core.diff.ListDiff
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.replaceAll
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-51 standard list "Subscribed mute sets": `a` pointers to [MuteSetEvent]s, anyone's, whose
 * entries the user applies on top of their own mute list. One per user, replaceable. Each entry is
 * `["a", "<mute set address>", "<relay hint>"]`.
 *
 * Like the other standard lists, entries can be public tags or NIP-44 private tags. [create],
 * [add] and [remove] carry every other public and private tag forward, including pointers to other
 * kinds and tags this class does not understand. [add] and [remove] stamp the new version after
 * the one they edit by default ([TimeUtils.nextCreatedAt]), so two edits within one second, or of
 * a version whose clock ran ahead, do not lose to NIP-01's same-`created_at` tie-break.
 *
 * Kept apart from the kind 10000 mute list on purpose: a client that rewrites its mute list from
 * its own model would drop pointers it does not know, and unsubscribe the user without a word.
 *
 * Not searchable: it holds only pointers, mostly encrypted.
 */
@Immutable
class SubscribedMuteSetsListEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : PrivateTagArrayEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    DiffableEvent<SubscribedMuteSetsListDiff>,
    AddressHintProvider {
    override fun addressHints() = tags.mapNotNull(AddressBookmark::parseAsHint)

    /** `SUBSCRIBED`: the public mute sets this list subscribes to (`a`). */
    override fun linkedAddressIds() = subscribedAddressIds()

    override fun diffFrom(older: Event): SubscribedMuteSetsListDiff? {
        if (older !is SubscribedMuteSetsListEvent || older.pubKey != pubKey || older.dTag() != dTag()) return null
        return SubscribedMuteSetsListDiff(
            ListDiff.of(older.publicSubscribedMuteSets(), publicSubscribedMuteSets(), { it.address }, { a, b -> a.relayHint == b.relayHint }),
            privateItemsChangeFrom(older),
        )
    }

    /** The public subscriptions: `a` pointers to kind [MuteSetEvent.KIND], in tag order. */
    fun publicSubscribedMuteSets(): List<AddressBookmark> = tags.subscribedMuteSetBookmarks()

    /** The public `a` entries' address ids, of any kind, in tag order; [publicSubscribedMuteSets] keeps only mute sets. */
    fun subscribedAddressIds(): List<String> = tags.mapNotNull(AddressBookmark::parseValidAddress)

    /** The private subscriptions, or null when [signer] cannot decrypt them. */
    suspend fun privateSubscribedMuteSets(signer: NostrSigner): List<AddressBookmark>? = privateTags(signer)?.subscribedMuteSetBookmarks()

    companion object {
        /**
         * Not a row in NIP-51 yet. 10026 was picked because nobody publishes it: it is in no registry,
         * and public relays held no event of this kind.
         */
        const val KIND = 10026
        const val FIXED_D_TAG = ""

        fun createAddress(pubKey: HexKey) = Address(KIND, pubKey, FIXED_D_TAG)

        suspend fun create(
            muteSet: AddressBookmark,
            isPrivate: Boolean,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): SubscribedMuteSetsListEvent =
            if (isPrivate) {
                create(publicMuteSets = emptyList(), privateMuteSets = listOf(muteSet), signer = signer, createdAt = createdAt)
            } else {
                create(publicMuteSets = listOf(muteSet), privateMuteSets = emptyList(), signer = signer, createdAt = createdAt)
            }

        /**
         * Adds [muteSet] to the public tags or to the private ones. An entry for the same address
         * in that part is replaced, so the list keeps one, with the new relay hint, at the end.
         *
         * When [isPrivate], the existing private tags are decrypted first, and re-encrypted with the
         * new entry. If [signer] cannot decrypt them, [add] throws what [PrivateTagArrayEvent.decrypt] threw
         * ([SignerExceptions.UnauthorizedDecryptionException] when [signer] is not the author)
         * rather than re-encrypt without them and lose them.
         */
        suspend fun add(
            earlierVersion: SubscribedMuteSetsListEvent,
            muteSet: AddressBookmark,
            isPrivate: Boolean,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): SubscribedMuteSetsListEvent =
            if (isPrivate) {
                resign(
                    tags = earlierVersion.tags,
                    privateTags = earlierVersion.decrypt(signer).replaceAll(muteSet.toTagIdOnly(), muteSet.toTagArray()),
                    signer = signer,
                    createdAt = createdAt,
                )
            } else {
                resign(
                    content = earlierVersion.content,
                    tags = earlierVersion.tags.replaceAll(muteSet.toTagIdOnly(), muteSet.toTagArray()),
                    signer = signer,
                    createdAt = createdAt,
                )
            }

        /**
         * Removes every entry for [muteSet], public and private.
         *
         * When the list has private tags and [signer] cannot decrypt them, [remove] throws what
         * [PrivateTagArrayEvent.decrypt] threw ([SignerExceptions.UnauthorizedDecryptionException] when [signer] is not
         * the author): the subscription may be among them, and republishing the list unchanged
         * would look like a removal that never happened.
         */
        suspend fun remove(
            earlierVersion: SubscribedMuteSetsListEvent,
            muteSet: Address,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): SubscribedMuteSetsListEvent {
            val idOnly = AddressBookmark.assemble(muteSet, null)
            val publicTags = earlierVersion.tags.remove(idOnly)
            if (earlierVersion.content.isBlank()) {
                return resign(content = earlierVersion.content, tags = publicTags, signer = signer, createdAt = createdAt)
            }
            return resign(tags = publicTags, privateTags = earlierVersion.decrypt(signer).remove(idOnly), signer = signer, createdAt = createdAt)
        }

        suspend fun resign(
            tags: TagArray,
            privateTags: TagArray,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ) = resign(
            content = PrivateTagsInContent.encryptNip44(privateTags, signer),
            tags = tags,
            signer = signer,
            createdAt = createdAt,
        )

        suspend fun resign(
            content: String,
            tags: TagArray,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): SubscribedMuteSetsListEvent = signer.sign(createdAt, KIND, tags, content)

        suspend fun create(
            publicMuteSets: List<AddressBookmark> = emptyList(),
            privateMuteSets: List<AddressBookmark> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): SubscribedMuteSetsListEvent = signer.sign(build(publicMuteSets, privateMuteSets, signer, createdAt))

        suspend fun build(
            publicMuteSets: List<AddressBookmark> = emptyList(),
            privateMuteSets: List<AddressBookmark> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<SubscribedMuteSetsListEvent>.() -> Unit = {},
        ) = eventTemplate<SubscribedMuteSetsListEvent>(
            kind = KIND,
            description = PrivateTagsInContent.encryptNip44(privateMuteSets.map { it.toTagArray() }.toTypedArray(), signer),
            createdAt = createdAt,
        ) {
            subscribedMuteSets(publicMuteSets)

            initializer()
        }
    }
}
