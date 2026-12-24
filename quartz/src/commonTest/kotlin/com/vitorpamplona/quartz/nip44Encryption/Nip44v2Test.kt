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
package com.vitorpamplona.quartz.nip44Encryption

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NIP-44v2 round-trip through the (privKey, pubKey) overloads. The spec vectors live in
 * [Nip44v2BaseTest].
 */
class Nip44v2Test {
    @Test
    fun encryptDecryptRoundTrip() {
        val nip44v2 = Nip44v2()
        val privA = "0000000000000000000000000000000000000000000000000000000000000001".hexToByteArray()
        val privB = "0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()
        val pubA = KeyPair(privA).pubKey
        val pubB = KeyPair(privB).pubKey

        val encrypted = nip44v2.encrypt("hello world", privA, pubB)
        val decrypted = nip44v2.decrypt(encrypted, privB, pubA)
        assertEquals("hello world", decrypted)
    }
}
