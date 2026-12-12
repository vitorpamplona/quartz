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

import com.vitorpamplona.quartz.utils.EofException
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.quartz.utils.ZlibDataFormatException

/**
 * Raw DEFLATE, zlib (RFC 1950) and gzip (RFC 1952) on the pure-Kotlin [RawInflate] and
 * [RawDeflate]: Quartz's Deflate, GZip and Zlib on targets with no zlib (the web). It answers as
 * java.util.zip does on the JVM: corrupt data throws [ZlibDataFormatException], and a gzip stream
 * that ends early throws [EofException].
 */
@InternalQuartzApi
object KotlinCompression {
    fun deflateRaw(input: ByteArray): ByteArray = RawDeflate.deflate(input)

    /** The raw DEFLATE stream in [input], or null once its output passes [maxBytes]. */
    fun inflateRaw(
        input: ByteArray,
        maxBytes: Int = Int.MAX_VALUE,
    ): ByteArray? {
        val out = ByteSink(initialCapacity(input.size, maxBytes))
        try {
            RawInflate.inflateAll(input, 0, out, maxBytes)
        } catch (e: RawInflate.Truncated) {
            throw ZlibDataFormatException("Truncated DEFLATE stream")
        } catch (e: RawInflate.TooLarge) {
            return null
        }
        return out.toByteArray()
    }

    /** A zlib stream: the header for DEFLATE with a 32 KiB window, the raw stream, its Adler-32. */
    fun zlibDeflate(input: ByteArray): ByteArray {
        val raw = RawDeflate.deflate(input)
        val out = ByteArray(raw.size + 6)
        out[0] = 0x78
        out[1] = 0x9C.toByte()
        raw.copyInto(out, 2)
        putIntBigEndian(out, raw.size + 2, adler32(input))
        return out
    }

    fun gzip(input: ByteArray): ByteArray {
        val raw = RawDeflate.deflate(input)
        val out = ByteArray(10 + raw.size + 8)
        // ID1 ID2, CM = deflate, no flags, no mtime, no extra flags, OS unknown.
        out[0] = 0x1F
        out[1] = 0x8B.toByte()
        out[2] = 8
        out[9] = 0xFF.toByte()
        raw.copyInto(out, 10)
        putIntLittleEndian(out, 10 + raw.size, crc32(input))
        putIntLittleEndian(out, 14 + raw.size, input.size)
        return out
    }

    /**
     * Every gzip member in [input], one after another as GZIPInputStream reads them, or null once
     * the output passes [maxBytes]. Bytes after the last member that don't start another are ignored.
     */
    fun gunzip(
        input: ByteArray,
        maxBytes: Int = Int.MAX_VALUE,
    ): ByteArray? {
        val out = ByteSink(initialCapacity(input.size, maxBytes))
        var pos = 0
        do {
            pos = gunzipMember(input, pos, out, maxBytes) ?: return null
        } while (input.size - pos >= 10 && input[pos] == 0x1F.toByte() && input[pos + 1] == 0x8B.toByte())
        return out.toByteArray()
    }

    /**
     * A first guess at the output size: four times the input, but no more than 1 MiB or
     * [maxBytes]. The sink grows past it, so a large input doesn't reserve a huge array up front.
     */
    private fun initialCapacity(
        inputSize: Int,
        maxBytes: Int,
    ): Int = minOf(inputSize * 4L, maxBytes.toLong(), 1L shl 20).toInt()

    private fun gunzipMember(
        input: ByteArray,
        start: Int,
        out: ByteSink,
        maxBytes: Int,
    ): Int? {
        fun need(at: Int) {
            if (at > input.size) throw EofException("Unexpected end of ZLIB input stream")
        }
        need(start + 10)
        if (input[start] != 0x1F.toByte() || input[start + 1] != 0x8B.toByte()) throw ZlibDataFormatException("Not in GZIP format")
        if (input[start + 2].toInt() != 8) throw ZlibDataFormatException("Unsupported compression method")
        val flags = input[start + 3].toInt()
        var pos = start + 10
        if (flags and FEXTRA != 0) {
            need(pos + 2)
            pos += 2 + ((input[pos].toInt() and 0xFF) or ((input[pos + 1].toInt() and 0xFF) shl 8))
        }
        if (flags and FNAME != 0) pos = skipZeroTerminated(input, pos)
        if (flags and FCOMMENT != 0) pos = skipZeroTerminated(input, pos)
        if (flags and FHCRC != 0) pos += 2
        need(pos)

        val before = out.size
        try {
            pos = RawInflate.inflateAll(input, pos, out, maxBytes)
        } catch (e: RawInflate.Truncated) {
            throw EofException("Unexpected end of ZLIB input stream")
        } catch (e: RawInflate.TooLarge) {
            return null
        }
        need(pos + 8)
        val size = out.size - before
        if (intLittleEndian(input, pos) != crc32(out.bytes, before, size)) throw ZlibDataFormatException("Corrupt GZIP trailer")
        if (intLittleEndian(input, pos + 4) != size) throw ZlibDataFormatException("Corrupt GZIP trailer")
        return pos + 8
    }

    private fun skipZeroTerminated(
        input: ByteArray,
        from: Int,
    ): Int {
        var i = from
        while (i < input.size && input[i] != 0.toByte()) i++
        if (i >= input.size) throw EofException("Unexpected end of ZLIB input stream")
        return i + 1
    }

    private const val FHCRC = 2
    private const val FEXTRA = 4
    private const val FNAME = 8
    private const val FCOMMENT = 16

    internal fun intLittleEndian(
        b: ByteArray,
        at: Int,
    ): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

    internal fun intBigEndian(
        b: ByteArray,
        at: Int,
    ): Int = ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun putIntLittleEndian(
        b: ByteArray,
        at: Int,
        v: Int,
    ) {
        for (i in 0 until 4) b[at + i] = (v ushr (8 * i)).toByte()
    }

    private fun putIntBigEndian(
        b: ByteArray,
        at: Int,
        v: Int,
    ) {
        for (i in 0 until 4) b[at + i] = (v ushr (24 - 8 * i)).toByte()
    }
}
