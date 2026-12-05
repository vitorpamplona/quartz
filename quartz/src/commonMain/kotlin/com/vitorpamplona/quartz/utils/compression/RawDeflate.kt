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

/**
 * A raw DEFLATE (RFC 1951) encoder in pure Kotlin, for targets with no zlib (the web): LZ77
 * over a 32 KiB window with hash chains, written as one block of the fixed Huffman codes, or as
 * stored blocks when those would be smaller (incompressible data), as zlib does. Its output is
 * valid DEFLATE that any inflater reads; it compresses less than zlib's dynamic codes.
 */
internal object RawDeflate {
    private const val WINDOW = 32768
    private const val MIN_MATCH = 3
    private const val MAX_MATCH = 258
    private const val MAX_CHAIN = 128
    private const val MAX_STORED = 65535
    private const val HASH_BITS = 15
    private const val HASH_SIZE = 1 shl HASH_BITS

    private val LENGTH_BASE = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
    private val LENGTH_EXTRA = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
    private val DIST_BASE =
        intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
    private val DIST_EXTRA = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)

    /** The fixed literal/length code of each symbol, bit-reversed for the LSB-first stream, and its length. */
    private val FIXED_CODE = IntArray(288)
    private val FIXED_LEN = IntArray(288)

    /** The fixed (5-bit) distance codes, bit-reversed. */
    private val DIST_CODE = IntArray(30) { reverse(it, 5) }

    init {
        for (s in 0 until 288) {
            val (code, len) =
                when {
                    s < 144 -> 0x30 + s to 8
                    s < 256 -> 0x190 + (s - 144) to 9
                    s < 280 -> (s - 256) to 7
                    else -> 0xC0 + (s - 280) to 8
                }
            FIXED_CODE[s] = reverse(code, len)
            FIXED_LEN[s] = len
        }
    }

    private fun reverse(
        code: Int,
        len: Int,
    ): Int {
        var r = 0
        var c = code
        repeat(len) {
            r = (r shl 1) or (c and 1)
            c = c ushr 1
        }
        return r
    }

    private class BitWriter(
        capacity: Int,
    ) {
        val out = ByteSink(capacity)

        // Int, not Long (emulated on Kotlin/JS): under 8 bits wait between writes of at most 13.
        private var buf = 0
        private var count = 0

        fun write(
            value: Int,
            bits: Int,
        ) {
            buf = buf or (value shl count)
            count += bits
            while (count >= 8) {
                out.add(buf and 0xFF)
                buf = buf ushr 8
                count -= 8
            }
        }

        fun flush(): ByteArray {
            if (count > 0) out.add(buf and 0xFF)
            buf = 0
            count = 0
            return out.toByteArray()
        }
    }

    private fun hash(
        data: ByteArray,
        i: Int,
    ): Int {
        val v = ((data[i].toInt() and 0xFF) shl 16) or ((data[i + 1].toInt() and 0xFF) shl 8) or (data[i + 2].toInt() and 0xFF)
        return (v * -0x61c88647) ushr (32 - HASH_BITS)
    }

    fun deflate(data: ByteArray): ByteArray {
        val fixed = fixedCodes(data)
        val blocks = maxOf(1, (data.size + MAX_STORED - 1) / MAX_STORED)
        return if (fixed.size > data.size + 5 * blocks) stored(data, blocks) else fixed
    }

    /** [data] as stored blocks: a byte for BFINAL and BTYPE = 00, LEN, NLEN, then the bytes. */
    private fun stored(
        data: ByteArray,
        blocks: Int,
    ): ByteArray {
        val out = ByteArray(data.size + 5 * blocks)
        var at = 0
        for (b in 0 until blocks) {
            val from = b * MAX_STORED
            val len = minOf(MAX_STORED, data.size - from)
            out[at] = if (b == blocks - 1) 1 else 0
            out[at + 1] = len.toByte()
            out[at + 2] = (len ushr 8).toByte()
            out[at + 3] = len.inv().toByte()
            out[at + 4] = (len.inv() ushr 8).toByte()
            data.copyInto(out, at + 5, from, from + len)
            at += 5 + len
        }
        return out
    }

    private fun fixedCodes(data: ByteArray): ByteArray {
        val n = data.size
        val w = BitWriter(n / 2 + 16)
        // One final block of the fixed codes: BFINAL = 1, BTYPE = 01.
        w.write(1, 1)
        w.write(1, 2)

        val head = IntArray(HASH_SIZE) { -1 }
        val prev = IntArray(minOf(n, WINDOW).coerceAtLeast(1))

        fun insert(i: Int) {
            if (i + MIN_MATCH <= n) {
                val h = hash(data, i)
                prev[i % prev.size] = head[h]
                head[h] = i
            }
        }

        var i = 0
        while (i < n) {
            var bestLen = 0
            var bestDist = 0
            if (i + MIN_MATCH <= n) {
                var candidate = head[hash(data, i)]
                var chain = MAX_CHAIN
                val maxLen = minOf(MAX_MATCH, n - i)
                while (candidate >= 0 && i - candidate <= WINDOW && chain-- > 0) {
                    if (data[candidate + bestLen] == data[i + bestLen]) {
                        var len = 0
                        while (len < maxLen && data[candidate + len] == data[i + len]) len++
                        if (len > bestLen) {
                            bestLen = len
                            bestDist = i - candidate
                            if (len == maxLen) break
                        }
                    }
                    val next = prev[candidate % prev.size]
                    // The slot was reused by a newer position: the chain ends here.
                    if (next >= candidate) break
                    candidate = next
                }
            }

            if (bestLen >= MIN_MATCH) {
                var s = 0
                while (s < 28 && LENGTH_BASE[s + 1] <= bestLen) s++
                w.write(FIXED_CODE[257 + s], FIXED_LEN[257 + s])
                w.write(bestLen - LENGTH_BASE[s], LENGTH_EXTRA[s])
                var d = 0
                while (d < 29 && DIST_BASE[d + 1] <= bestDist) d++
                w.write(DIST_CODE[d], 5)
                w.write(bestDist - DIST_BASE[d], DIST_EXTRA[d])
                repeat(bestLen) { insert(i++) }
            } else {
                val b = data[i].toInt() and 0xFF
                w.write(FIXED_CODE[b], FIXED_LEN[b])
                insert(i++)
            }
        }
        w.write(FIXED_CODE[256], FIXED_LEN[256])
        return w.flush()
    }
}
