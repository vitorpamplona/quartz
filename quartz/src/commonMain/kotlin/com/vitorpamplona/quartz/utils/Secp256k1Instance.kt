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
package com.vitorpamplona.quartz.utils

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.utils.secp256k1.secp256k1Backend

/**
 * Thin wrapper over secp256k1-kmp. The library exposes the same [Secp256k1] API on
 * every target (JNI on Android/JVM, cinterop on Native), so a single common
 * implementation serves them all.
 */
object Secp256k1Instance {
    private val h02 = Hex.decode("02")

    // libsecp256k1 wherever it builds; see Secp256k1Backend.
    private val secp256k1 = secp256k1Backend

    fun compressedPubKeyFor(privKey: ByteArray): ByteArray = secp256k1.pubKeyCompress(secp256k1.pubkeyCreate(privKey))

    fun isPrivateKeyValid(il: ByteArray): Boolean = secp256k1.secKeyVerify(il)

    /**
     * Whether [xOnly] is a Nostr public key: the 32-byte x of a point on the curve. About half of
     * all 32-byte values are not, and a key that is not can never sign or be encrypted to.
     */
    fun isValidXOnlyPubKey(xOnly: ByteArray): Boolean {
        if (xOnly.size != 32) return false
        return try {
            // Parses the point before it negates it, and throws when there is none.
            secp256k1.pubKeyNegate(h02 + xOnly)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun signSchnorr(
        data: ByteArray,
        privKey: ByteArray,
        nonce: ByteArray? = RandomInstance.bytes(32),
    ): ByteArray = secp256k1.signSchnorr(data, privKey, nonce)

    fun signSchnorr(
        data: ByteArray,
        privKey: ByteArray,
    ): ByteArray = secp256k1.signSchnorr(data, privKey, null)

    // The backend always derives the pubkey itself: ignore the cached one.
    fun signSchnorrWithXOnlyPubKey(
        data: ByteArray,
        privKey: ByteArray,
        xOnlyPubKey: ByteArray,
        nonce: ByteArray? = RandomInstance.bytes(32),
    ): ByteArray = secp256k1.signSchnorr(data, privKey, nonce)

    fun verifySchnorr(
        signature: ByteArray,
        hash: ByteArray,
        pubKey: ByteArray,
    ): Boolean = secp256k1.verifySchnorr(signature, hash, pubKey)

    fun privateKeyAdd(
        first: ByteArray,
        second: ByteArray,
    ): ByteArray = secp256k1.privKeyTweakAdd(first, second)

    fun pubKeyTweakMulCompact(
        pubKey: ByteArray,
        privateKey: ByteArray,
    ): ByteArray = secp256k1.pubKeyTweakMul(h02 + pubKey, privateKey).copyOfRange(1, 33)

    /**
     * BIP-341 / BIP-32 style additive tweak.
     *
     * Returns `pubKey + tweak·G` as a 33-byte compressed point.
     *
     * @param pubKey 32-byte x-only public key (the input is assumed to have the
     *               implicit even-y parity used by BIP-341 internal keys), or a
     *               33-byte compressed public key.
     * @param tweak  32-byte scalar.
     */
    fun pubKeyTweakAdd(
        pubKey: ByteArray,
        tweak: ByteArray,
    ): ByteArray {
        val full = if (pubKey.size == 32) h02 + pubKey else pubKey
        return secp256k1.pubKeyCompress(secp256k1.pubKeyTweakAdd(full, tweak))
    }

    /**
     * Negate a private key: returns `(n - d) mod n` as 32 bytes.
     *
     * Used by the BIP-341 `taproot_tweak_seckey` algorithm when the internal
     * key's public point has odd y.
     */
    fun privKeyNegate(privKey: ByteArray): ByteArray = secp256k1.privKeyNegate(privKey)
}
