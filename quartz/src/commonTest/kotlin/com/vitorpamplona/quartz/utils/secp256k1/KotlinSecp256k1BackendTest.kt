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

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [KotlinSecp256k1Backend], the backend for targets libsecp256k1 doesn't build for, answers as
 * this platform's [secp256k1Backend] does: libsecp256k1 on every target Quartz has today, so
 * this is a parity test against it (on a web target it would compare the backend with itself).
 */
class KotlinSecp256k1BackendTest {
    private val lib = secp256k1Backend
    private val kt = KotlinSecp256k1Backend

    private val nMinus1 = "fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364140".hexToByteArray()
    private val n = "fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141".hexToByteArray()

    private fun key(): ByteArray {
        while (true) {
            val k = RandomInstance.bytes(32)
            if (lib.secKeyVerify(k)) return k
        }
    }

    private fun scalar(v: Int) = ByteArray(32).also { it[31] = v.toByte() }

    @Test
    fun keysAndPointsMatchLibsecp256k1() {
        repeat(50) {
            val d = key()
            val t = key()
            val pub = lib.pubkeyCreate(d)
            assertEquals(65, pub.size)
            assertContentEquals(pub, kt.pubkeyCreate(d))
            val pub33 = lib.pubKeyCompress(pub)
            assertContentEquals(pub33, kt.pubKeyCompress(pub))
            assertContentEquals(pub33, kt.pubKeyCompress(pub33))

            assertContentEquals(lib.privKeyNegate(d), kt.privKeyNegate(d))
            assertContentEquals(lib.privKeyTweakAdd(d, t), kt.privKeyTweakAdd(d, t))
            assertContentEquals(lib.privKeyTweakMul(d, t), kt.privKeyTweakMul(d, t))

            for (p in listOf(pub33, pub)) {
                assertContentEquals(lib.pubKeyNegate(p), kt.pubKeyNegate(p))
                assertContentEquals(lib.pubKeyTweakAdd(p, t), kt.pubKeyTweakAdd(p, t))
                assertContentEquals(lib.pubKeyTweakMul(p, t), kt.pubKeyTweakMul(p, t))
            }
            val other = lib.pubKeyCompress(lib.pubkeyCreate(t))
            assertContentEquals(lib.pubKeyCombine(arrayOf(pub33, other)), kt.pubKeyCombine(arrayOf(pub33, other)))
        }
    }

    @Test
    fun schnorrMatchesLibsecp256k1() {
        repeat(50) {
            val d = key()
            val xOnly = lib.pubKeyCompress(lib.pubkeyCreate(d)).copyOfRange(1, 33)
            val msg = RandomInstance.bytes(32)
            for (aux in listOf(RandomInstance.bytes(32), null)) {
                val sig = lib.signSchnorr(msg, d, aux)
                assertContentEquals(sig, kt.signSchnorr(msg, d, aux))
                assertTrue(kt.verifySchnorr(sig, msg, xOnly))
                val bad = sig.copyOf().also { it[63] = (it[63].toInt() xor 1).toByte() }
                assertFalse(lib.verifySchnorr(bad, msg, xOnly))
                assertFalse(kt.verifySchnorr(bad, msg, xOnly))
            }
        }
    }

    @Test
    fun invalidInputThrowsOnBoth() {
        val d = key()
        val pub = lib.pubKeyCompress(lib.pubkeyCreate(d))
        val zero = ByteArray(32)
        val notAPoint =
            ByteArray(33).also {
                it[0] = 2
                it.fill(0xFF.toByte(), 1)
            }
        val cases: List<Pair<String, (Secp256k1Backend) -> Any>> =
            listOf(
                "pubkeyCreate(0)" to { b -> b.pubkeyCreate(zero) },
                "pubkeyCreate(n)" to { b -> b.pubkeyCreate(n) },
                "signSchnorr with key 0" to { b -> b.signSchnorr(RandomInstance.bytes(32), zero, null) },
                "privKeyTweakAdd to 0" to { b -> b.privKeyTweakAdd(d, lib.privKeyNegate(d)) },
                "privKeyTweakMul by 0" to { b -> b.privKeyTweakMul(d, zero) },
                "privKeyTweakMul by n" to { b -> b.privKeyTweakMul(d, n) },
                "pubKeyTweakMul off the curve" to { b -> b.pubKeyTweakMul(notAPoint, d) },
                "pubKeyCombine to infinity" to { b -> b.pubKeyCombine(arrayOf(pub, lib.pubKeyNegate(pub))) },
            )
        for ((name, op) in cases) {
            assertFails(name) { op(lib) }
            assertFails(name) { op(kt) }
        }
        // secp256k1-kmp returns a 33-byte input to pubKeyCompress unchecked; the Kotlin backend checks it.
        assertFails { kt.pubKeyCompress(notAPoint) }
        assertFalse(kt.secKeyVerify(zero))
        assertFalse(kt.secKeyVerify(n))
    }

    @Test
    fun scalarMulModN() {
        assertContentEquals(scalar(6), ScalarModN.mul(scalar(2), scalar(3)))
        // (n-1)^2 = (-1)^2 = 1, and (n-1)·2 = n-2: both wrap.
        assertContentEquals(scalar(1), ScalarModN.mul(nMinus1, nMinus1))
        assertContentEquals(lib.privKeyNegate(scalar(2)), ScalarModN.mul(nMinus1, scalar(2)))
        val d = key()
        assertContentEquals(d, ScalarModN.mul(d, scalar(1)))
        assertContentEquals(lib.privKeyNegate(d), ScalarModN.mul(d, nMinus1))
    }
}
