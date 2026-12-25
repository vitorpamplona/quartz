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
package com.vitorpamplona.quartz.nip65RelayList

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseReplaceableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.diff.DiffableEvent
import com.vitorpamplona.quartz.nip01Core.diff.ListDiff
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.Volatile

@Immutable
class AdvertisedRelayListEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseReplaceableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    DiffableEvent<AdvertisedRelayListDiff> {
    override fun diffFrom(older: Event): AdvertisedRelayListDiff? {
        if (older !is AdvertisedRelayListEvent || older.pubKey != pubKey) return null
        return AdvertisedRelayListDiff(ListDiff.of(older.relaysByUrl(), relaysByUrl(), { it.relayUrl }, { a, b -> a.type == b.type }))
    }

    // The outbox model asks these per followed author on every feed assembly; the event is
    // immutable, so each list is parsed once. [NOT_PARSED] tells "not yet" from a null result.
    // Unsynchronized on purpose: a race parses twice and stores equal lists.
    @Volatile private var allReadCache: Any? = NOT_PARSED

    @Volatile private var allWriteCache: Any? = NOT_PARSED

    /** One entry per relay: a separate read tag and write tag for the same URL mean both. */
    private fun relaysByUrl(): List<AdvertisedRelayInfo> {
        val byUrl = LinkedHashMap<NormalizedRelayUrl, AdvertisedRelayType>()
        tags.forEach { tag ->
            val info = AdvertisedRelayInfo.parse(tag) ?: return@forEach
            val current = byUrl[info.relayUrl]
            byUrl[info.relayUrl] = if (current == null || current == info.type) info.type else AdvertisedRelayType.BOTH
        }
        return byUrl.map { (url, type) -> AdvertisedRelayInfo(url, type) }
    }

    fun relays() = tags.mapNotNull(AdvertisedRelayInfo::parse)

    fun relaysNorm() = tags.mapNotNull(AdvertisedRelayInfo::parseNorm)

    fun readRelays() = tags.mapNotNull(AdvertisedRelayInfo::parseRead).ifEmpty { null }

    /** Read-marked relays without local ones. Deprecated: see [AdvertisedRelayInfo.parseReadNorm]. */
    @Deprecated(
        "Drops local relays, which is the app's call: it depends on whose list this is. Use allReadRelaysNorm() for your own " +
            "list, and filter someone else's with isDialableFromOthers(). Returns every relay from 3.0.0.",
        ReplaceWith(
            "allReadRelaysNorm()?.filter { it.isDialableFromOthers() }?.ifEmpty { null }",
            "com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers",
        ),
    )
    @Suppress("DEPRECATION")
    fun readRelaysNorm() = tags.mapNotNull(AdvertisedRelayInfo::parseReadNorm).ifEmpty { null }

    /**
     * Every read-marked relay, local ones included. As is for the user's OWN list; filter
     * someone else's with [com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers]
     * before dialing.
     */
    fun allReadRelaysNorm(): List<NormalizedRelayUrl>? {
        val cached = allReadCache
        if (cached !== NOT_PARSED) {
            @Suppress("UNCHECKED_CAST")
            return cached as List<NormalizedRelayUrl>?
        }
        return tags.mapNotNull(AdvertisedRelayInfo::parseReadNormUnfiltered).ifEmpty { null }.also { allReadCache = it }
    }

    fun writeRelays() = tags.mapNotNull(AdvertisedRelayInfo::parseWrite).ifEmpty { null }

    /** Write-marked relays without local ones. Deprecated: see [AdvertisedRelayInfo.parseWriteNorm]. */
    @Deprecated(
        "Drops local relays, which is the app's call: it depends on whose list this is. Use allWriteRelaysNorm() for your own " +
            "list, and filter someone else's with isDialableFromOthers(). Returns every relay from 3.0.0.",
        ReplaceWith(
            "allWriteRelaysNorm()?.filter { it.isDialableFromOthers() }?.ifEmpty { null }",
            "com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers",
        ),
    )
    @Suppress("DEPRECATION")
    fun writeRelaysNorm() = tags.mapNotNull(AdvertisedRelayInfo::parseWriteNorm).ifEmpty { null }

    /**
     * Every write-marked relay, local ones included. As is for the user's OWN list; filter
     * someone else's with [com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers]
     * before dialing.
     */
    fun allWriteRelaysNorm(): List<NormalizedRelayUrl>? {
        val cached = allWriteCache
        if (cached !== NOT_PARSED) {
            @Suppress("UNCHECKED_CAST")
            return cached as List<NormalizedRelayUrl>?
        }
        return tags.mapNotNull(AdvertisedRelayInfo::parseWriteNormUnfiltered).ifEmpty { null }.also { allWriteCache = it }
    }

    companion object {
        const val KIND = 10002
        const val ALT = "Relay list to discover the user's content"

        private val NOT_PARSED = Any()

        fun createAddress(pubKey: HexKey): Address = Address(KIND, pubKey, FIXED_D_TAG)

        fun createAddressATag(pubKey: HexKey): ATag = ATag(KIND, pubKey, FIXED_D_TAG, null)

        fun createAddressTag(pubKey: HexKey): String = Address.assemble(KIND, pubKey, FIXED_D_TAG)

        suspend fun replaceRelayListWith(
            earlierVersion: AdvertisedRelayListEvent,
            newRelays: List<AdvertisedRelayInfo>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AdvertisedRelayListEvent {
            val tags = earlierVersion.tags.filter(AdvertisedRelayInfo::notMatch)
            val relayTags = newRelays.map { it.toTagArray() }

            return signer.sign(createdAt, KIND, (tags + relayTags).toTypedArray(), earlierVersion.content)
        }

        suspend fun createFromScratch(
            relays: List<AdvertisedRelayInfo>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ) = create(relays, signer, createdAt)

        fun build(
            relays: List<AdvertisedRelayInfo>,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<AdvertisedRelayListEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            relays(relays)
            initializer()
        }

        suspend fun create(
            list: List<AdvertisedRelayInfo>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): AdvertisedRelayListEvent = signer.sign(build(list, createdAt))

        fun create(
            list: List<AdvertisedRelayInfo>,
            signer: NostrSignerSync,
            createdAt: Long = TimeUtils.now(),
        ): AdvertisedRelayListEvent = signer.sign(build(list, createdAt))
    }
}
