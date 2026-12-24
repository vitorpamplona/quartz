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
package com.vitorpamplona.quartz.nip47WalletConnect.events

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.events.eTag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.utils.TimeUtils

@Immutable
class NwcResponseEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    EventHintProvider {
    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    // NIP-47: a response carries a single `p` (the requesting client) and a single `e` (the request).
    override fun linkedPubKeys() = listOfNotNull(requestAuthor())

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    override fun linkedEventIds() = listOfNotNull(requestId())

    override fun isContentEncoded() = true

    fun requestAuthor(): HexKey? = tags.firstNotNullOfOrNull(PTag::parseKey)

    fun requestId(): HexKey? = tags.firstNotNullOfOrNull(ETag::parseId)

    fun talkingWith(oneSideHex: String): HexKey = if (pubKey == oneSideHex) requestAuthor() ?: pubKey else pubKey

    fun canDecrypt(signer: NostrSigner) = pubKey == signer.pubKey || requestAuthor() == signer.pubKey

    suspend fun decrypt(signer: NostrSigner): Response {
        if (!canDecrypt(signer)) throw SignerExceptions.UnauthorizedDecryptionException()

        val json = signer.decrypt(content, talkingWith(signer.pubKey))
        return OptimizedJsonMapper.fromJsonTo<Response>(json)
    }

    companion object {
        const val KIND = 23195

        /** The unsigned answer to [request]: [response] encrypted by [signer] to the request's author. */
        suspend fun build(
            response: Response,
            request: NwcRequestEvent,
            signer: NostrSigner,
            useNip44: Boolean = false,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<NwcResponseEvent>.() -> Unit = {},
        ): EventTemplate<NwcResponseEvent> {
            val serializedResponse = OptimizedJsonMapper.toJson(response)
            val encrypted =
                if (useNip44) {
                    signer.nip44Encrypt(serializedResponse, request.pubKey)
                } else {
                    signer.nip04Encrypt(serializedResponse, request.pubKey)
                }

            return eventTemplate(KIND, encrypted, createdAt) {
                pTag(PTag(request.pubKey))
                eTag(ETag(request.id))
                initializer()
            }
        }

        /**
         * Creates an NWC response event (server-side).
         *
         * @param response the NWC response object to send
         * @param requestEvent the original request event being responded to
         * @param signer the wallet service signer
         * @param useNip44 whether to use NIP-44 encryption (default: false for NIP-04)
         * @param createdAt event timestamp
         */
        suspend fun createResponse(
            response: Response,
            requestEvent: NwcRequestEvent,
            signer: NostrSigner,
            useNip44: Boolean = false,
            createdAt: Long = TimeUtils.now(),
        ): NwcResponseEvent = signer.sign(build(response, requestEvent, signer, useNip44, createdAt))
    }
}

@Deprecated(
    "Renamed to NwcResponseEvent. Kind 23195 is the generic NIP-47 wallet response, not only a zap payment. Removed in 3.0.0.",
    ReplaceWith("NwcResponseEvent", "com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent"),
)
typealias LnZapPaymentResponseEvent = NwcResponseEvent
