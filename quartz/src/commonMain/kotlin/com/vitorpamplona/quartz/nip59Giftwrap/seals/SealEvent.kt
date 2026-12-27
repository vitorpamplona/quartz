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
package com.vitorpamplona.quartz.nip59Giftwrap.seals

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip44Encryption.Nip44
import com.vitorpamplona.quartz.nip44Encryption.Nip44v1
import com.vitorpamplona.quartz.nip59Giftwrap.HasInnerEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.concurrent.Volatile

@Immutable
class SealEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    HasInnerEvent {
    // `@Volatile`: set by the decrypting coroutine in [unsealThrowing], read
    // by relay socket threads walking the wrap → seal → rumor chain.
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    override var innerEventId: HexKey? = null

    fun copyNoContent(): SealEvent {
        val copy =
            SealEvent(
                id,
                pubKey,
                createdAt,
                tags,
                "",
                sig,
            )

        copy.innerEventId = innerEventId

        return copy
    }

    override fun isContentEncoded() = true

    suspend fun unsealThrowing(signer: NostrSigner): Event = unsealed(unsealRumorThrowing(signer))

    /**
     * The rumor exactly as this seal carries it — its claimed `pubkey` NOT yet overwritten by the
     * seal's — in one decrypt. For a caller that must run the NIP-59 anti-spoofing check itself
     * (rumor author == seal author) and then still wants the merged event: pass the result to
     * [unsealed] rather than decrypting again.
     */
    suspend fun unsealRumorThrowing(signer: NostrSigner): Rumor = Rumor.fromJson(plainContent(signer))

    /** [rumor] (decrypted from this seal) merged into the inner event, recorded as [innerEventId]. */
    fun unsealed(rumor: Rumor): Event {
        val event = rumor.mergeWith(this)
        innerEventId = event.id

        return event
    }

    suspend fun unsealOrNull(signer: NostrSigner): Event? =
        try {
            unsealThrowing(signer)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w("RumorEvent", "Fail to decrypt or parse Rumor", e)
            null
        }

    private suspend fun plainContent(signer: NostrSigner): String {
        if (content.isEmpty()) return ""

        // A seal's author is proven by its encryption alone, so only NIP-44 qualifies (v2, or v1
        // for seals from before v2). The NIP-04 forms the lenient decrypt opens carry no MAC: from
        // any old kind-4 ciphertext between two users, anyone could shape a "seal" from one of them.
        check(Nip44.payloadVersion(content) >= Nip44v1.EncryptedInfo.V) { "Seal ${id.take(8)} is not NIP-44 encrypted" }

        return signer.nip44Decrypt(content, pubKey)
    }

    companion object {
        const val KIND = 13

        suspend fun create(
            event: Event,
            encryptTo: HexKey,
            signer: NostrSigner,
            expirationDelta: Long? = null,
            createdAt: Long = TimeUtils.now(),
        ): SealEvent {
            val rumor = Rumor.create(event)
            return create(rumor, encryptTo, signer, expirationDelta, createdAt)
        }

        /**
         * The unsigned seal: [rumor] NIP-44 encrypted by [signer] (the author, who signs it) to
         * [encryptTo]. [expirationDelta] adds an `expiration` that far past the (randomized)
         * [createdAt], plus two days so the randomization never expires the seal before it arrives.
         *
         * NIP-59 seals say nothing about who wrote them or with what, so sign the result with a
         * signer that adds no client tag ([withoutClientTag]), as [create] does.
         */
        suspend fun build(
            rumor: Rumor,
            encryptTo: HexKey,
            signer: NostrSigner,
            expirationDelta: Long? = null,
            createdAt: Long = TimeUtils.randomWithTwoDays(),
            initializer: TagArrayBuilder<SealEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, signer.nip44Encrypt(Rumor.toJson(rumor), encryptTo), createdAt) {
            expirationDelta?.let { expiration(createdAt + it + TimeUtils.twoDays()) }
            initializer()
        }

        suspend fun create(
            rumor: Rumor,
            encryptTo: HexKey,
            signer: NostrSigner,
            expirationDelta: Long? = null,
            createdAt: Long = TimeUtils.randomWithTwoDays(),
        ): SealEvent = signer.withoutClientTag().sign(build(rumor, encryptTo, signer, expirationDelta, createdAt))
    }
}

@Deprecated(
    "Renamed to SealEvent. NIP-59 names kind 13 the seal.",
    ReplaceWith("SealEvent", "com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent"),
)
typealias SealedRumorEvent = SealEvent
