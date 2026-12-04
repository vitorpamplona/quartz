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
package com.vitorpamplona.quartz.utils.compression

import com.vitorpamplona.quartz.utils.ZlibDataFormatException

/**
 * A raw DEFLATE (RFC 1951) decoder in pure Kotlin, for targets with no zlib (the web): Quartz's
 * Deflate, GZip and Zlib run on it there. It decodes a whole stream at once into a [ByteSink],
 * so back-references read the output itself and need no separate window.
 */
internal class RawInflate(
    private val input: ByteArray,
    start: Int,
    private val end: Int,
    private val out: ByteSink,
    private val maxBytes: Int = Int.MAX_VALUE,
) {
    /** The input ends before the stream does. */
    class Truncated : Exception()

    /** The output would pass the caller's limit. */
    class TooLarge : Exception()

    private var pos = start
    private var bitBuf = 0
    private var bitCount = 0

    /**
     * Decodes the stream to its last block, returning the offset of the first byte after it.
     * Corrupt data throws [ZlibDataFormatException]; see [Truncated] and [TooLarge].
     */
    fun inflate(): Int {
        do {
            val last = bits(1) == 1
            when (bits(2)) {
                0 -> stored()
                1 -> codes(FIXED_LITERALS, FIXED_DISTANCES)
                2 -> dynamic()
                else -> throw ZlibDataFormatException("invalid block type")
            }
        } while (!last)
        // The rest of the last byte is padding.
        bitBuf = 0
        bitCount = 0
        return pos
    }

    private fun bits(n: Int): Int {
        var v = bitBuf
        while (bitCount < n) {
            if (pos >= end) throw Truncated()
            v = v or ((input[pos++].toInt() and 0xFF) shl bitCount)
            bitCount += 8
        }
        bitBuf = v ushr n
        bitCount -= n
        return v and ((1 shl n) - 1)
    }

    private fun room(n: Int) {
        if (out.size.toLong() + n > maxBytes) throw TooLarge()
    }

    private fun stored() {
        bitBuf = 0
        bitCount = 0
        if (pos + 4 > end) throw Truncated()
        val len = (input[pos].toInt() and 0xFF) or ((input[pos + 1].toInt() and 0xFF) shl 8)
        val nlen = (input[pos + 2].toInt() and 0xFF) or ((input[pos + 3].toInt() and 0xFF) shl 8)
        if (len != (nlen.inv() and 0xFFFF)) throw ZlibDataFormatException("invalid stored block lengths")
        pos += 4
        if (pos + len > end) throw Truncated()
        room(len)
        out.add(input, pos, len)
        pos += len
    }

    private fun decode(h: Huffman): Int {
        var code = 0
        var first = 0
        var index = 0
        for (len in 1..MAX_BITS) {
            code = code or bits(1)
            val count = h.count[len]
            if (code - count < first) return h.symbol[index + (code - first)]
            index += count
            first += count
            first = first shl 1
            code = code shl 1
        }
        throw ZlibDataFormatException("invalid Huffman code")
    }

    private fun codes(
        literals: Huffman,
        distances: Huffman,
    ) {
        while (true) {
            val symbol = decode(literals)
            when {
                symbol < 256 -> {
                    room(1)
                    out.add(symbol)
                }

                symbol == 256 -> {
                    return
                }

                else -> {
                    val s = symbol - 257
                    if (s >= 29) throw ZlibDataFormatException("invalid literal/length code")
                    val length = LENGTH_BASE[s] + bits(LENGTH_EXTRA[s])
                    val d = decode(distances)
                    if (d >= 30) throw ZlibDataFormatException("invalid distance code")
                    val distance = DIST_BASE[d] + bits(DIST_EXTRA[d])
                    if (distance > out.size) throw ZlibDataFormatException("invalid distance too far back")
                    room(length)
                    out.copyBack(distance, length)
                }
            }
        }
    }

    private fun dynamic() {
        val nlen = bits(5) + 257
        val ndist = bits(5) + 1
        val ncode = bits(4) + 4
        if (nlen > 286 || ndist > 30) throw ZlibDataFormatException("too many length or distance codes")

        val lengths = IntArray(MAX_CODES)
        for (i in 0 until ncode) lengths[CODE_LENGTH_ORDER[i]] = bits(3)
        val lencode = Huffman(lengths, 0, 19, allowIncomplete = false)

        var index = 0
        while (index < nlen + ndist) {
            var symbol = decode(lencode)
            if (symbol < 16) {
                lengths[index++] = symbol
            } else {
                var len = 0
                when (symbol) {
                    16 -> {
                        if (index == 0) throw ZlibDataFormatException("invalid bit length repeat")
                        len = lengths[index - 1]
                        symbol = 3 + bits(2)
                    }

                    17 -> {
                        symbol = 3 + bits(3)
                    }

                    else -> {
                        symbol = 11 + bits(7)
                    }
                }
                if (index + symbol > nlen + ndist) throw ZlibDataFormatException("invalid bit length repeat")
                repeat(symbol) { lengths[index++] = len }
            }
        }
        if (lengths[256] == 0) throw ZlibDataFormatException("invalid code -- missing end-of-block")

        // An incomplete code is fine when it has one symbol (a single distance, or none): zlib's rule.
        val literals = Huffman(lengths, 0, nlen, allowIncomplete = false)
        val distances = Huffman(lengths, nlen, ndist, allowIncomplete = true)
        codes(literals, distances)
    }

    /** A canonical Huffman code, as counts per length and symbols in code order (zlib's puff). */
    class Huffman(
        lengths: IntArray,
        offset: Int,
        n: Int,
        allowIncomplete: Boolean,
    ) {
        val count = IntArray(MAX_BITS + 1)
        val symbol = IntArray(n)

        init {
            for (i in 0 until n) count[lengths[offset + i]]++
            var left = 1
            for (len in 1..MAX_BITS) {
                left = (left shl 1) - count[len]
                if (left < 0) throw ZlibDataFormatException("invalid code lengths set: over-subscribed")
            }
            val used = n - count[0]
            if (left > 0 && !(allowIncomplete || used <= 1)) {
                throw ZlibDataFormatException("invalid code lengths set: incomplete")
            }
            val offs = IntArray(MAX_BITS + 1)
            for (len in 1 until MAX_BITS) offs[len + 1] = offs[len] + count[len]
            for (i in 0 until n) {
                val l = lengths[offset + i]
                if (l != 0) symbol[offs[l]++] = i
            }
            count[0] = 0
        }
    }

    companion object {
        private const val MAX_BITS = 15
        private const val MAX_CODES = 286 + 30

        private val LENGTH_BASE = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
        private val LENGTH_EXTRA = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
        private val DIST_BASE =
            intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
        private val DIST_EXTRA = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)
        private val CODE_LENGTH_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

        private val FIXED_LITERALS: Huffman by lazy {
            val lengths =
                IntArray(288) { i ->
                    if (i < 144) {
                        8
                    } else if (i < 256) {
                        9
                    } else if (i < 280) {
                        7
                    } else {
                        8
                    }
                }
            Huffman(lengths, 0, 288, allowIncomplete = false)
        }

        private val FIXED_DISTANCES: Huffman by lazy {
            // 30 codes of 5 bits is an incomplete code (32 would fill it): RFC 1951 says so.
            Huffman(IntArray(30) { 5 }, 0, 30, allowIncomplete = true)
        }
    }
}
