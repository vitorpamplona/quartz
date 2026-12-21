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
package com.vitorpamplona.quartz.nipBCOnchainZaps.address

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Vectors from Bitcoin Core's `base58_encode_decode.json`. */
class Base58Test {
    private val vectors =
        listOf(
            "" to "",
            "61" to "2g",
            "626262" to "a3gV",
            "636363" to "aPEr",
            "73696d706c792061206c6f6e6720737472696e67" to "2cFupjhnEsSn59qHXstmK2ffpLv2",
            "00eb15231dfceb60925886b67d065299925915aeb172c06647" to "1NS17iag9jJgTHD1VXjvLCEnZuQ3rJDE9L",
            "516b6fcd0f" to "ABnLTmg",
            "bf4f89001e670274dd" to "3SEo3LWLoPntC",
            "572e4794" to "3EFU7m",
            "ecac89cad93923c02321" to "EJDM8drfXA6uyA",
            "10c8511e" to "Rt5zm",
            "00000000000000000000" to "1111111111",
        )

    @Test
    fun encodesCoreVectors() {
        vectors.forEach { (hex, b58) -> assertEquals(b58, Base58.encode(hex.hexToByteArray()), hex) }
    }

    @Test
    fun decodesCoreVectors() {
        vectors.forEach { (hex, b58) -> assertEquals(hex, Base58.decode(b58).toHexKey(), b58) }
    }

    @Test
    fun checkRoundTripsAndRejectsATamperedChecksum() {
        val payload = "0062e907b15cbf27d5425399ebf6f0fb50ebb88f18".hexToByteArray()
        val encoded = Base58.encodeCheck(payload)
        assertEquals("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", encoded)
        assertEquals(payload.toHexKey(), Base58.decodeCheck(encoded).toHexKey())

        assertFailsWith<IllegalArgumentException> { Base58.decodeCheck("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb") }
    }

    @Test
    fun rejectsCharactersOutsideTheAlphabet() {
        // 0, O, I and l are left out of Base58 because they look alike.
        listOf("0", "O", "I", "l", "1A1zP1eP5QGefi2DMPTfTL5SLmv7Divf*a", "é").forEach {
            assertFailsWith<IllegalArgumentException>(it) { Base58.decode(it) }
        }
    }

    @Test
    fun rejectsOverlongInput() {
        assertFailsWith<IllegalArgumentException> { Base58.decode("2".repeat(Base58.MAX_DECODE_LENGTH + 1)) }
    }
}
