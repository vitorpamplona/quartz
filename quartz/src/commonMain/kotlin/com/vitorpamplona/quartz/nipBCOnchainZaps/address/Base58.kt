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

import com.vitorpamplona.crypto.sha2.sha256

/**
 * Bitcoin's Base58 and Base58Check encodings, as used by legacy `1…` (P2PKH)
 * and `3…` (P2SH) addresses.
 *
 * Base58Check appends the first four bytes of `SHA256(SHA256(payload))` to
 * the payload before encoding and verifies them on decode.
 */
object Base58 {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    /** Longest string [decode] accepts: far beyond any address, short enough to bound the O(n²) loop. */
    const val MAX_DECODE_LENGTH = 128

    private const val CHECKSUM_SIZE = 4

    private val INDEXES =
        IntArray(128) { -1 }.also { table ->
            ALPHABET.forEachIndexed { i, c -> table[c.code] = i }
        }

    /** Encode [input] as Base58, one leading `1` per leading zero byte. */
    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""

        var zeros = 0
        while (zeros < input.size && input[zeros].toInt() == 0) zeros++

        // Big-endian base-256 → base-58, most significant digit last.
        val digits = IntArray(input.size * 2)
        var length = 0
        for (i in zeros until input.size) {
            var carry = input[i].toInt() and 0xFF
            var j = 0
            while (j < length || carry != 0) {
                if (j < length) carry += digits[j] shl 8
                digits[j] = carry % 58
                carry /= 58
                j++
            }
            length = j
        }

        val sb = StringBuilder(zeros + length)
        repeat(zeros) { sb.append('1') }
        for (k in length - 1 downTo 0) sb.append(ALPHABET[digits[k]])
        return sb.toString()
    }

    /**
     * Decode a Base58 string.
     *
     * @throws IllegalArgumentException on a character outside the alphabet or
     *         an input longer than [MAX_DECODE_LENGTH].
     */
    fun decode(input: String): ByteArray {
        require(input.length <= MAX_DECODE_LENGTH) { "base58 input too long" }
        if (input.isEmpty()) return ByteArray(0)

        var zeros = 0
        while (zeros < input.length && input[zeros] == '1') zeros++

        // Base-58 → base-256, least significant byte first.
        val bytes = IntArray(input.length)
        var length = 0
        for (i in zeros until input.length) {
            val c = input[i]
            val value = if (c.code < 128) INDEXES[c.code] else -1
            require(value >= 0) { "invalid base58 character '$c'" }
            var carry = value
            var j = 0
            while (j < length || carry != 0) {
                if (j < length) carry += bytes[j] * 58
                bytes[j] = carry and 0xFF
                carry = carry shr 8
                j++
            }
            length = j
        }

        val out = ByteArray(zeros + length)
        for (k in 0 until length) out[zeros + k] = bytes[length - 1 - k].toByte()
        return out
    }

    /** Base58Check: [payload] followed by its 4-byte double-SHA256 checksum, Base58-encoded. */
    fun encodeCheck(payload: ByteArray): String = encode(payload + checksum(payload))

    /**
     * Decode a Base58Check string and return its payload, checksum removed.
     *
     * @throws IllegalArgumentException when the string is not Base58, is too
     *         short to hold a checksum, or the checksum does not match.
     */
    fun decodeCheck(input: String): ByteArray {
        val raw = decode(input)
        require(raw.size > CHECKSUM_SIZE) { "base58check input too short" }
        val payload = raw.copyOfRange(0, raw.size - CHECKSUM_SIZE)
        val expected = checksum(payload)
        for (i in 0 until CHECKSUM_SIZE) {
            require(raw[payload.size + i] == expected[i]) { "invalid base58check checksum" }
        }
        return payload
    }

    private fun checksum(payload: ByteArray): ByteArray = sha256(sha256(payload)).copyOfRange(0, CHECKSUM_SIZE)
}
