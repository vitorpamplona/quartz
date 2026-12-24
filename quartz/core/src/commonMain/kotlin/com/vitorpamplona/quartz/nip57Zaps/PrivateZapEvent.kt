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
package com.vitorpamplona.quartz.nip57Zaps

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.tagArray
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.TimeUtils

@Immutable
class PrivateZapEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    EventHintProvider,
    AddressHintProvider,
    PubKeyHintProvider {
    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    override fun linkedPubKeys() = zappedAuthor()

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    override fun linkedEventIds() = zappedPost()

    override fun addressHints() = tags.fastMapNotNull(ATag::parseAsHint)

    override fun linkedAddressIds() = zappedAddresses()

    // The hidden copy of a private zap request carries the request's own targets, so these
    // mirror [ZapRequestEvent]'s accessors (and their list-returning shape).

    /** The zapped users (`p`). */
    fun zappedAuthor(): List<HexKey> = tags.fastMapNotNull(PTag::parseKey)

    /** The zapped events (`e`). */
    fun zappedPost(): List<HexKey> = tags.fastMapNotNull(ETag::parseId)

    /** The zapped addressables (`a`), as validated address ids. */
    fun zappedAddresses(): List<String> = tags.fastMapNotNull(ATag::parseValidAddress)

    companion object {
        const val KIND = 9733
        const val ALT = "Private zap"

        /**
         * The hidden copy of a private zap request: the request's [requestTags], kept in their
         * order, and the zapper's [message]. Pass the tags without the request's `anon` marker,
         * as PrivateZapRequestBuilder does: this copy is what gets encrypted into that marker.
         */
        fun build(
            requestTags: TagArray,
            message: String = "",
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<PrivateZapEvent>.() -> Unit = {},
        ) = EventTemplate<PrivateZapEvent>(createdAt, KIND, requestTags + tagArray(initializer), message)

        suspend fun create(
            signer: NostrSigner,
            tags: Array<Array<String>> = emptyArray(),
            content: String = "",
            createdAt: Long = TimeUtils.now(),
        ): PrivateZapEvent = signer.sign(build(tags, content, createdAt))

        fun create(
            signer: NostrSignerSync,
            tags: Array<Array<String>> = emptyArray(),
            content: String = "",
            createdAt: Long = TimeUtils.now(),
        ): PrivateZapEvent = signer.sign(build(tags, content, createdAt))
    }
}

@Deprecated(
    "Renamed to PrivateZapEvent. Follows the NIP-57 zap naming (ZapRequestEvent, ZapReceiptEvent). Removed in 3.0.0.",
    ReplaceWith("PrivateZapEvent", "com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent"),
)
typealias LnZapPrivateEvent = PrivateZapEvent
