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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.utils.secp256k1.KotlinSecp256k1Backend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class XOnlyPubKeyTest {
    @Test
    fun onlyAnXOnTheCurveIsAPublicKey() {
        assertTrue(Secp256k1Instance.isValidXOnlyPubKey(KeyPair().pubKey))
        // BIP-340's test vectors 5 and 14: not on the curve, and not below the field size.
        assertFalse(Secp256k1Instance.isValidXOnlyPubKey("eefdea4cdb677750a420fee807eacf21eb9898ae79b9768766e4faa04a2d4a34".hexToByteArray()))
        assertFalse(Secp256k1Instance.isValidXOnlyPubKey("fffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc30".hexToByteArray()))
        assertFalse(Secp256k1Instance.isValidXOnlyPubKey(ByteArray(32)))
        assertFalse(Secp256k1Instance.isValidXOnlyPubKey(ByteArray(0)))
        assertFalse(Secp256k1Instance.isValidXOnlyPubKey(ByteArray(33) { 2 }))
    }

    /** The check relies on negating a key failing when it is not one, on every backend. */
    @Test
    fun thePureKotlinBackendAgrees() {
        for (x in 0..40) {
            val key = ByteArray(32).also { it[31] = x.toByte() }
            val kotlin = runCatching { KotlinSecp256k1Backend.pubKeyNegate(byteArrayOf(2) + key) }.isSuccess
            assertEquals(kotlin, Secp256k1Instance.isValidXOnlyPubKey(key), "x = $x")
        }
    }
}
