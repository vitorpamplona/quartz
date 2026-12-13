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
package com.vitorpamplona.quartz.concord.envelope

import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.concord.crypto.GroupKey
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync

/**
 * An author deleting their own giftwraps from a stream's relays (CORD-01 "Deletions").
 *
 * A wrap is signed by the shared stream key, so deleting it "by author" would let any keyholder
 * delete anyone's; relays instead honor a giftwrap deletion from the wrap's `p`-tagged key
 * (NIP-59). A client holding the author's secret writes that `p` as the author's derived
 * [key] for the rumor at its stream address (`concord/wrap-owner`, CORD-02 A.6), so any of the
 * author's clients finds ([ownerP] against the wrap's `p`) and deletes ([deletion]) every copy
 * later without having saved anything. Without the author's secret the derived key links the
 * wrap to nobody.
 */
object ConcordWrapOwner {
    /** A giftwrap deletion outlives any honest re-broadcast of what it deletes, then leaves: 90 days. */
    const val WRAP_DELETION_EXPIRY_SECS = 90L * 24 * 60 * 60

    /** An in-stream delete whose giftwraps are gone from the relays expires after 30 days (or with the message). */
    const val SCRUBBED_DELETE_EXPIRY_SECS = 30L * 24 * 60 * 60

    /** The giftwrap kind a [deletion] names in its `k`. */
    const val KIND_WRAP = ConcordStreamEnvelope.KIND_WRAP

    /** The author's derived wrap-owner key for [rumorId] at [streamAddress] (32-byte x-only). */
    fun key(
        authorSecretKey: ByteArray,
        streamAddress: ByteArray,
        rumorId: HexKey,
    ): GroupKey = ConcordKeyDerivation.wrapOwnerKey(authorSecretKey, streamAddress, rumorId.hexToByteArray())

    /** The `p` a wrap of [rumorId] at [streamAddress] carries: the derived key's when [authorSecretKey] is held, else a fresh one. */
    fun ownerP(
        authorSecretKey: ByteArray?,
        streamAddress: ByteArray,
        rumorId: HexKey,
    ): HexKey =
        if (authorSecretKey != null) {
            key(authorSecretKey, streamAddress, rumorId).publicKeyHex
        } else {
            KeyPair().pubKey.toHexKey()
        }

    /** Whether [wrap]'s `p` is the derived [owner] key's, i.e. [owner] may delete it. */
    fun owns(
        wrap: Event,
        owner: GroupKey,
    ): Boolean =
        wrap.tags
            .firstOrNull { it.size >= 2 && it[0] == "p" }
            ?.get(1)
            ?.equals(owner.publicKeyHex, ignoreCase = true) == true

    /**
     * A NIP-09 deletion of the giftwraps [wrapIds], signed by [signer] (the derived owner key, or a
     * stream key for relays that judge by author), its `k` naming the giftwrap kind and expiring
     * [WRAP_DELETION_EXPIRY_SECS] after [createdAt], once nothing could re-broadcast them.
     */
    fun deletion(
        wrapIds: List<HexKey>,
        signer: GroupKey,
        createdAt: Long,
    ): Event {
        val tags = wrapIds.map { arrayOf("e", it) } + listOf(arrayOf("k", KIND_WRAP.toString()), arrayOf("expiration", (createdAt + WRAP_DELETION_EXPIRY_SECS).toString()))
        return NostrSignerSync(KeyPair(privKey = signer.secretKey)).signNormal(createdAt, 5, tags.toTypedArray(), "")
    }

    /**
     * The expiration an in-stream delete may carry once its target's giftwraps were deleted from
     * the relays: [SCRUBBED_DELETE_EXPIRY_SECS] after [now], or the message's own [messageExpiry] if
     * sooner; null (never expire) when the scrub didn't reach every relay both ways.
     */
    fun scrubbedDeleteExpiry(
        byOwner: Boolean,
        byPlane: Boolean,
        messageExpiry: Long?,
        now: Long,
    ): Long? {
        if (!byOwner || !byPlane) return null
        val until = now + SCRUBBED_DELETE_EXPIRY_SECS
        return if (messageExpiry != null) minOf(messageExpiry, until) else until
    }
}
