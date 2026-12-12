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
package com.vitorpamplona.quartz.utils.secp256k1

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.schnorr256k1.kotlin.Schnorr256k1

/**
 * [Secp256k1Backend] on the pure-Kotlin libschnorr256k1-kotlin, for targets libsecp256k1 doesn't
 * build for (JS and Wasm). Its curve code is variable-time, so on those targets a secret key's
 * timing can leak: libsecp256k1 stays the backend everywhere it builds.
 *
 * It answers as libsecp256k1 does: 65-byte uncompressed points, and invalid input, or a zero or
 * infinite result, throws [IllegalArgumentException].
 */
@InternalQuartzApi
object KotlinSecp256k1Backend : Secp256k1Backend {
    private fun invalid(what: String): Nothing = throw IllegalArgumentException("Invalid $what")

    /** The library hands some points back compressed; libsecp256k1's contract is uncompressed. */
    private fun uncompressed(point: ByteArray?): ByteArray? =
        when (point?.size) {
            null -> null
            65 -> point
            else -> Schnorr256k1.pubkeyParse(point)
        }

    override fun pubkeyCreate(seckey: ByteArray): ByteArray = uncompressed(Schnorr256k1.pubkeyCreate(seckey)) ?: invalid("secret key")

    override fun pubKeyCompress(pubkey: ByteArray): ByteArray = Schnorr256k1.pubkeyCompress(pubkey) ?: invalid("public key")

    override fun secKeyVerify(seckey: ByteArray): Boolean = Schnorr256k1.seckeyVerify(seckey)

    override fun signSchnorr(
        data: ByteArray,
        seckey: ByteArray,
        auxrand32: ByteArray?,
    ): ByteArray = Schnorr256k1.schnorrSign(data, seckey, auxrand32) ?: invalid("signing input")

    override fun verifySchnorr(
        signature: ByteArray,
        data: ByteArray,
        pub: ByteArray,
    ): Boolean = Schnorr256k1.schnorrVerify(signature, data, pub)

    override fun privKeyNegate(privkey: ByteArray): ByteArray = Schnorr256k1.privkeyNegate(privkey) ?: invalid("private key")

    override fun privKeyTweakAdd(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = Schnorr256k1.privkeyTweakAdd(privkey, tweak) ?: invalid("private key or tweak")

    override fun privKeyTweakMul(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray {
        // libsecp256k1 takes a key and a tweak in [1, n); their product mod n can't be zero, n being prime.
        if (!Schnorr256k1.seckeyVerify(privkey)) invalid("private key")
        if (!Schnorr256k1.seckeyVerify(tweak)) invalid("tweak")
        return ScalarModN.mul(privkey, tweak)
    }

    override fun pubKeyNegate(pubkey: ByteArray): ByteArray = uncompressed(Schnorr256k1.pubkeyNegate(pubkey)) ?: invalid("public key")

    override fun pubKeyTweakAdd(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = uncompressed(Schnorr256k1.pubkeyTweakAdd(pubkey, tweak)) ?: invalid("public key or tweak")

    override fun pubKeyTweakMul(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = uncompressed(Schnorr256k1.pubkeyTweakMul(pubkey, tweak)) ?: invalid("public key or tweak")

    override fun pubKeyCombine(pubkeys: Array<ByteArray>): ByteArray = uncompressed(Schnorr256k1.pubkeyCombine(pubkeys.asList())) ?: invalid("public keys")
}

/**
 * Multiplication of two 32-byte big-endian scalars mod n, the group order: the one scalar
 * operation libschnorr256k1-kotlin doesn't expose. Double-and-add over eight 32-bit limbs,
 * little-endian. Variable-time, like the rest of [KotlinSecp256k1Backend].
 */
@InternalQuartzApi
object ScalarModN {
    private const val MASK = 0xFFFFFFFFL

    private val N = limbs("fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141".hexToByteArray())

    /** a·b mod n, for a, b < n. */
    fun mul(
        a: ByteArray,
        b: ByteArray,
    ): ByteArray {
        require(a.size == 32 && b.size == 32) { "Scalars must be 32 bytes" }
        val x = limbs(a)
        val r = IntArray(8)
        for (i in 0 until 256) {
            addModN(r, r)
            if ((b[i shr 3].toInt() shr (7 - (i and 7))) and 1 == 1) addModN(r, x)
        }
        return bytes(r)
    }

    /** r = (r + y) mod n, for r, y < n; [y] may be [r]. */
    private fun addModN(
        r: IntArray,
        y: IntArray,
    ) {
        var carry = 0L
        for (i in 0 until 8) {
            val s = (r[i].toLong() and MASK) + (y[i].toLong() and MASK) + carry
            r[i] = s.toInt()
            carry = s ushr 32
        }
        // r + y < 2n: at most one subtraction, and one that wraps mod 2^256 when the sum carried out.
        if (carry != 0L || !lessThanN(r)) {
            var borrow = 0L
            for (i in 0 until 8) {
                val d = (r[i].toLong() and MASK) - (N[i].toLong() and MASK) - borrow
                r[i] = d.toInt()
                borrow = if (d < 0) 1L else 0L
            }
        }
    }

    private fun lessThanN(r: IntArray): Boolean {
        for (i in 7 downTo 0) {
            val a = r[i].toLong() and MASK
            val n = N[i].toLong() and MASK
            if (a != n) return a < n
        }
        return false
    }

    private fun limbs(b: ByteArray): IntArray =
        IntArray(8) { i ->
            val o = 28 - 4 * i
            ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
                ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
        }

    private fun bytes(r: IntArray): ByteArray {
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val o = 28 - 4 * i
            out[o] = (r[i] ushr 24).toByte()
            out[o + 1] = (r[i] ushr 16).toByte()
            out[o + 2] = (r[i] ushr 8).toByte()
            out[o + 3] = r[i].toByte()
        }
        return out
    }
}
