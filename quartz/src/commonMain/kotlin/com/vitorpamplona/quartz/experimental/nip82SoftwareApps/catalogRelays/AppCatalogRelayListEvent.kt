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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.encryption.signNip51List
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-82 app catalog relays: where a user fetches software from (kinds 32267, 30063, 3063 and
 * 30267). The `r` tags take NIP-65's `read` and `write` markers, and relays can be private, in
 * `.content`, as in any NIP-51 list. One per user, replaceable.
 *
 * Like NIP-65's list it keeps local relays: whether to dial one is the app's call.
 */
@Immutable
class AppCatalogRelayListEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : PrivateTagArrayEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    fun publicRelays(): List<AdvertisedRelayInfo> = tags.catalogRelays()

    /** The private relays, or null when [signer] cannot decrypt them. */
    suspend fun privateRelays(signer: NostrSigner): List<AdvertisedRelayInfo>? = privateTags(signer)?.catalogRelays()

    /** The public relays to fetch software from. */
    fun publicReadRelays(): List<NormalizedRelayUrl> = publicRelays().readable()

    /** Every relay to fetch software from, the private ones too when [signer] can read them. */
    suspend fun readRelays(signer: NostrSigner): List<NormalizedRelayUrl> = (publicRelays() + privateRelays(signer).orEmpty()).readable()

    /** Every relay to publish software to, the private ones too when [signer] can read them. */
    suspend fun writeRelays(signer: NostrSigner): List<NormalizedRelayUrl> = (publicRelays() + privateRelays(signer).orEmpty()).filter { it.type.isWrite() }.map { it.relayUrl }.distinct()

    companion object {
        const val KIND = 10067

        fun createAddress(pubKey: HexKey): Address = Address(KIND, pubKey, "")

        private fun List<AdvertisedRelayInfo>.readable() = filter { it.type.isRead() }.map { it.relayUrl }.distinct()

        /**
         * Replaces the relays of [earlierVersion], public and private, keeping every other tag.
         * Throws what [PrivateTagArrayEvent.decrypt] throws when [signer] can't read the private tags.
         */
        suspend fun updateRelayList(
            earlierVersion: AppCatalogRelayListEvent,
            publicRelays: List<AdvertisedRelayInfo>,
            privateRelays: List<AdvertisedRelayInfo>,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AppCatalogRelayListEvent =
            signer.signNip51List(
                createdAt = createdAt,
                kind = KIND,
                tags = earlierVersion.tags.remove(AdvertisedRelayInfo::match) + publicRelays.map { it.toTagArray() },
                privateTags = earlierVersion.decrypt(signer).remove(AdvertisedRelayInfo::match) + privateRelays.map { it.toTagArray() },
            )

        suspend fun create(
            publicRelays: List<AdvertisedRelayInfo> = emptyList(),
            privateRelays: List<AdvertisedRelayInfo> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): AppCatalogRelayListEvent = signer.sign(build(publicRelays, privateRelays, signer, createdAt))

        suspend fun build(
            publicRelays: List<AdvertisedRelayInfo> = emptyList(),
            privateRelays: List<AdvertisedRelayInfo> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<AppCatalogRelayListEvent>.() -> Unit = {},
        ) = eventTemplate<AppCatalogRelayListEvent>(
            kind = KIND,
            description = PrivateTagsInContent.encryptNip44(privateRelays.map { it.toTagArray() }.toTypedArray(), signer),
            createdAt = createdAt,
        ) {
            catalogRelays(publicRelays)

            initializer()
        }
    }
}
