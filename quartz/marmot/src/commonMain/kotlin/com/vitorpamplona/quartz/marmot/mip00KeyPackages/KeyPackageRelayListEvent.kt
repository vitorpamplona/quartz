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
package com.vitorpamplona.quartz.marmot.mip00KeyPackages

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.tags.KeyPackageRelayTag
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseReplaceableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.diff.ContentChange
import com.vitorpamplona.quartz.nip01Core.diff.DiffableEvent
import com.vitorpamplona.quartz.nip01Core.diff.ListDiff
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip51Lists.relayLists.RelayListDiff
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Marmot KeyPackage Relay List Event (MIP-00) — kind 10051.
 *
 * Replaceable event that advertises which relays hold this user's MLS KeyPackages.
 * Other clients query this to discover where to fetch KeyPackages for group invitations.
 *
 * Uses the same "relay" tag format as NIP-17's DmRelayListEvent (kind 10050)
 * but serves a different purpose: KeyPackage discovery vs DM inbox routing.
 */
@Immutable
class KeyPackageRelayListEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseReplaceableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    DiffableEvent<RelayListDiff> {
    override fun diffFrom(older: Event): RelayListDiff? {
        if (older !is KeyPackageRelayListEvent || older.pubKey != pubKey) return null
        return RelayListDiff(ListDiff.of(older.allRelays(), allRelays(), { it }), ContentChange.NONE)
    }

    /**
     * Relays from this list, with local-network entries dropped.
     *
     * Deprecated: whether a local relay may be dialed depends on whose list this is, which
     * only the app knows. Kept filtering until 3.0.0 so apps notice before they start
     * reading local entries; it returns every relay from 3.0.0.
     */
    @Deprecated(
        "Drops local relays, which is the app's call: it depends on whose list this is. Use allRelays() for your own " +
            "list, and filter someone else's with isDialableFromOthers(). Returns every relay from 3.0.0.",
        ReplaceWith(
            "allRelays().filter { it.isDialableFromOthers() }",
            "com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers",
        ),
    )
    @Suppress("DEPRECATION")
    fun relays(): List<NormalizedRelayUrl> = tags.mapNotNull(KeyPackageRelayTag::parse)

    /**
     * Every relay in this list, including local ones.
     *
     * As is for the user's OWN published list. A user who configured a local relay meant it,
     * and a filtered form would report their list as empty — which a publisher then treats as
     * "unconfigured" and answers with a default set the user never chose. For someone else's
     * list, filter with [com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers]
     * before dialing: their local relay names their machine, not ours.
     */
    fun allRelays(): List<NormalizedRelayUrl> = tags.mapNotNull(KeyPackageRelayTag::parseUnfiltered)

    companion object {
        const val KIND = 10051

        fun createAddress(pubKey: HexKey): Address = Address(KIND, pubKey, FIXED_D_TAG)

        fun createAddressTag(pubKey: HexKey): String = Address.assemble(KIND, pubKey, FIXED_D_TAG)

        fun build(
            relays: List<NormalizedRelayUrl>,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<KeyPackageRelayListEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            relays(relays)
            initializer()
        }

        suspend fun create(
            relays: List<NormalizedRelayUrl>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): KeyPackageRelayListEvent = signer.sign(build(relays, createdAt))

        fun create(
            relays: List<NormalizedRelayUrl>,
            signer: NostrSignerSync,
            createdAt: Long = TimeUtils.now(),
        ): KeyPackageRelayListEvent = signer.sign(build(relays, createdAt))

        suspend fun updateRelayList(
            earlierVersion: KeyPackageRelayListEvent,
            relays: List<NormalizedRelayUrl>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): KeyPackageRelayListEvent {
            val tags =
                earlierVersion.tags
                    .filter { it.isEmpty() || it[0] != KeyPackageRelayTag.TAG_NAME }
                    .plus(relays.map { KeyPackageRelayTag.assemble(it) })
                    .toTypedArray()

            return signer.sign(createdAt, KIND, tags, earlierVersion.content)
        }
    }
}
