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
 * Deflate, GZip and Zlib run on it there. Back-references read [out] itself, so it needs no
 * separate window: a streaming caller may drop all but the last 32 KiB of [out] between calls.
 *
 * It decodes incrementally: [setInput] hands it bytes and [inflate] decodes until the stream
 * ends ([finished]), the input runs out ([starved]), or the output reaches a target. When the
 * input runs out in the middle of a block header or a symbol, it rewinds to where that started
 * and keeps those few bytes for the next [setInput]. Literals and matches are never decoded twice;
 * a dynamic block's header is one unit, so input that ends inside it decodes it again.
 * Literal/length and distance codes up to [FAST_BITS] long come from a lookup table.
 */
internal class RawInflate(
    private val out: ByteSink,
    private val maxBytes: Int = Int.MAX_VALUE,
) {
    // Output already in the sink belongs to another stream (an earlier gzip member): out of reach.
    private val floor = out.size

    /** The input ends before the stream does. */
    class Truncated : Exception()

    /** The output would pass the caller's limit. */
    class TooLarge : Exception()

    /** The input ran out in the middle of a unit: [inflate] rewinds to the unit's start. */
    private object Starved : Exception()

    private var input = EMPTY
    private var pos = 0
    private var end = 0

    // Where the bytes from the last setInput start: anything before was held back from earlier input.
    private var callerStart = 0
    private var bitBuf = 0
    private var bitCount = 0

    private var state = BLOCK
    private var last = false
    private var storedLeft = 0
    private var literals = FIXED_LITERALS
    private var distances = FIXED_DISTANCES

    // Where the unit being decoded started, to rewind to when the input runs out.
    private var markPos = 0
    private var markBuf = 0
    private var markCount = 0

    /** True once the last block has ended. */
    var finished = false
        private set

    /** True when the last [inflate] stopped for lack of input: every byte given was read or held back. */
    var starved = false
        private set

    /**
     * Inflates from [length] bytes of [bytes] at [offset] next, dropping any input given before
     * and not read, but keeping the bytes held back from a unit the input ended in the middle of.
     * [bytes] isn't copied unless bytes were held back.
     */
    fun setInput(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ) {
        val held = if (starved) end - pos else maxOf(0, callerStart - pos)
        starved = false
        if (held == 0) {
            input = bytes
            pos = offset
            end = offset + length
            callerStart = offset
        } else {
            val joined = ByteArray(held + length)
            input.copyInto(joined, 0, pos, pos + held)
            bytes.copyInto(joined, held, offset, offset + length)
            input = joined
            pos = 0
            end = joined.size
            callerStart = held
        }
    }

    /** Bytes from the last [setInput] not read yet: after a [finished] stream, what follows it. */
    fun remaining(): Int = if (starved) 0 else end - maxOf(pos, callerStart)

    /**
     * Reads [n] byte-aligned bytes (a zlib or gzip header or trailer), or returns null and holds
     * back what there is when fewer than [n] are left.
     */
    fun takeAligned(n: Int): ByteArray? {
        if (end - pos < n) {
            holdBack()
            return null
        }
        val bytes = input.copyOfRange(pos, pos + n)
        pos += n
        return bytes
    }

    /**
     * Decodes until the stream is [finished], the input runs out ([starved]), or [out] holds
     * [outputTarget] bytes or more. Corrupt data throws [ZlibDataFormatException]; past
     * [maxBytes] of output, [TooLarge].
     */
    fun inflate(outputTarget: Int = Int.MAX_VALUE) {
        try {
            while (!finished && out.size < outputTarget) {
                when (state) {
                    BLOCK -> block()
                    STORED -> stored(outputTarget)
                    else -> codes(outputTarget)
                }
            }
            unreadWholeBytes()
        } catch (e: Starved) {
            pos = markPos
            bitBuf = markBuf
            bitCount = markCount
            unreadWholeBytes()
            holdBack()
        }
    }

    /**
     * The input ran out: copies the bytes left over, a unit's start, out of the caller's array,
     * which the caller may refill before the next [setInput] (as GitPackReader does).
     */
    private fun holdBack() {
        input = input.copyOfRange(pos, end)
        pos = 0
        end = input.size
        callerStart = 0
        starved = true
    }

    private fun mark() {
        markPos = pos
        markBuf = bitBuf
        markCount = bitCount
    }

    /**
     * Gives back the whole bytes the bit buffer read ahead, so the input is left at the first
     * byte not used. They were all read from the current input: each call starts with under 8
     * buffered bits, and this runs before every return.
     */
    private fun unreadWholeBytes() {
        val whole = bitCount ushr 3
        pos -= whole
        bitCount -= whole shl 3
        bitBuf = bitBuf and ((1 shl bitCount) - 1)
    }

    private fun bits(n: Int): Int {
        var v = bitBuf
        while (bitCount < n) {
            if (pos >= end) throw Starved
            v = v or ((input[pos++].toInt() and 0xFF) shl bitCount)
            bitCount += 8
        }
        bitBuf = v ushr n
        bitCount -= n
        return v and ((1 shl n) - 1)
    }

    private fun room(n: Int) {
        // Int math (Long is emulated on Kotlin/JS): both sides are non-negative, so no overflow.
        if (n > maxBytes - out.size) throw TooLarge()
    }

    private fun block() {
        mark()
        last = bits(1) == 1
        when (bits(2)) {
            0 -> {
                // Stored: the rest of this byte is padding, then LEN and NLEN.
                bitBuf = 0
                bitCount = bitCount and 7.inv()
                unreadWholeBytes()
                if (end - pos < 4) throw Starved
                val len = (input[pos].toInt() and 0xFF) or ((input[pos + 1].toInt() and 0xFF) shl 8)
                val nlen = (input[pos + 2].toInt() and 0xFF) or ((input[pos + 3].toInt() and 0xFF) shl 8)
                if (len != (nlen.inv() and 0xFFFF)) throw ZlibDataFormatException("invalid stored block lengths")
                pos += 4
                storedLeft = len
                state = STORED
            }

            1 -> {
                literals = FIXED_LITERALS
                distances = FIXED_DISTANCES
                state = CODES
            }

            2 -> {
                dynamic()
                state = CODES
            }

            else -> {
                throw ZlibDataFormatException("invalid block type")
            }
        }
    }

    private fun endBlock() {
        state = BLOCK
        if (last) {
            finished = true
            // The rest of the last byte is padding.
            bitCount = bitCount and 7.inv()
            bitBuf = 0
        }
    }

    private fun stored(outputTarget: Int) {
        if (storedLeft > 0) {
            mark()
            if (pos >= end) throw Starved
            val n = minOf(storedLeft, end - pos, maxOf(1, outputTarget - out.size))
            room(n)
            out.add(input, pos, n)
            pos += n
            storedLeft -= n
        }
        if (storedLeft == 0) endBlock()
    }

    private fun decode(h: Huffman): Int {
        // Peek up to FAST_BITS without waiting for input: near the end there may be fewer.
        while (bitCount < FAST_BITS && pos < end) {
            bitBuf = bitBuf or ((input[pos++].toInt() and 0xFF) shl bitCount)
            bitCount += 8
        }
        val entry = h.fast[bitBuf and FAST_MASK]
        val len = entry and 0xF
        if (len != 0 && len <= bitCount) {
            bitBuf = bitBuf ushr len
            bitCount -= len
            return entry ushr 4
        }
        return decodeSlow(h)
    }

    /** One bit at a time (zlib's puff), for codes longer than [FAST_BITS]. */
    private fun decodeSlow(h: Huffman): Int {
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

    private fun codes(outputTarget: Int) {
        val literals = literals
        val distances = distances
        while (out.size < outputTarget) {
            mark()
            val symbol = decode(literals)
            when {
                symbol < 256 -> {
                    room(1)
                    out.add(symbol)
                }

                symbol == 256 -> {
                    endBlock()
                    return
                }

                else -> {
                    val s = symbol - 257
                    if (s >= 29) throw ZlibDataFormatException("invalid literal/length code")
                    val length = LENGTH_BASE[s] + bits(LENGTH_EXTRA[s])
                    val d = decode(distances)
                    if (d >= 30) throw ZlibDataFormatException("invalid distance code")
                    val distance = DIST_BASE[d] + bits(DIST_EXTRA[d])
                    if (distance > out.size - floor) throw ZlibDataFormatException("invalid distance too far back")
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
        val lencode = Huffman(lengths, 0, 19, CODE_LENGTHS)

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

        literals = Huffman(lengths, 0, nlen, LITERALS_OR_DISTANCES)
        distances = Huffman(lengths, nlen, ndist, LITERALS_OR_DISTANCES)
    }

    /**
     * A canonical Huffman code, as counts per length and symbols in code order (zlib's puff),
     * plus a [FAST_BITS] lookup table of `symbol shl 4 or length` (0: a longer code) indexed by
     * the next input bits.
     */
    class Huffman(
        lengths: IntArray,
        offset: Int,
        n: Int,
        incomplete: Int,
    ) {
        val count = IntArray(MAX_BITS + 1)
        val symbol = IntArray(n)
        val fast = IntArray(1 shl FAST_BITS)

        init {
            for (i in 0 until n) count[lengths[offset + i]]++
            count[0] = 0
            var left = 1
            for (len in 1..MAX_BITS) {
                left = (left shl 1) - count[len]
                if (left < 0) throw ZlibDataFormatException("invalid code lengths set: over-subscribed")
            }
            if (left > 0) {
                // zlib's rule: an incomplete code is only an empty one, or, for literal/length
                // and distance codes, a single code of one bit.
                val used = (1..MAX_BITS).sumOf { count[it] }
                val allowed =
                    incomplete == ANY_INCOMPLETE ||
                        used == 0 ||
                        (incomplete == LITERALS_OR_DISTANCES && used == 1 && count[1] == 1)
                if (!allowed) throw ZlibDataFormatException("invalid code lengths set: incomplete")
            }
            val offs = IntArray(MAX_BITS + 1)
            for (len in 1 until MAX_BITS) offs[len + 1] = offs[len] + count[len]
            for (i in 0 until n) {
                val l = lengths[offset + i]
                if (l != 0) symbol[offs[l]++] = i
            }

            // The canonical code of each symbol (RFC 1951 3.2.2), bit-reversed, since DEFLATE
            // packs Huffman codes from their most significant bit.
            val next = IntArray(MAX_BITS + 1)
            var code = 0
            for (len in 1..MAX_BITS) {
                code = (code + count[len - 1]) shl 1
                next[len] = code
            }
            for (i in 0 until n) {
                val l = lengths[offset + i]
                if (l == 0) continue
                val c = next[l]++
                if (l > FAST_BITS) continue
                var reversed = 0
                for (b in 0 until l) reversed = reversed or (((c ushr b) and 1) shl (l - 1 - b))
                val entry = (i shl 4) or l
                var fill = reversed
                while (fill < fast.size) {
                    fast[fill] = entry
                    fill += 1 shl l
                }
            }
        }
    }

    companion object {
        private const val MAX_BITS = 15
        private const val MAX_CODES = 286 + 30
        private const val FAST_BITS = 9
        private const val FAST_MASK = (1 shl FAST_BITS) - 1

        private const val BLOCK = 0
        private const val STORED = 1
        private const val CODES = 2

        // Which incomplete codes a Huffman accepts.
        private const val CODE_LENGTHS = 0
        private const val LITERALS_OR_DISTANCES = 1
        private const val ANY_INCOMPLETE = 2

        private val EMPTY = ByteArray(0)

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
            Huffman(lengths, 0, 288, CODE_LENGTHS)
        }

        private val FIXED_DISTANCES: Huffman by lazy {
            // 30 codes of 5 bits is an incomplete code (32 would fill it): RFC 1951 says so.
            Huffman(IntArray(30) { 5 }, 0, 30, ANY_INCOMPLETE)
        }

        /**
         * Decodes the whole raw DEFLATE stream at [start] of [input] into [out], returning the
         * offset of the first byte after it; [Truncated] if [input] ends first.
         */
        fun inflateAll(
            input: ByteArray,
            start: Int,
            out: ByteSink,
            maxBytes: Int = Int.MAX_VALUE,
        ): Int {
            val inflater = RawInflate(out, maxBytes)
            inflater.setInput(input, start, input.size - start)
            inflater.inflate()
            if (!inflater.finished) throw Truncated()
            return input.size - inflater.remaining()
        }
    }
}
