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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.utils.EofException
import com.vitorpamplona.quartz.utils.ZlibDataFormatException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The pure-Kotlin DEFLATE, zlib and gzip the web targets run on: vectors made by zlib itself
 * (dynamic, stored and fixed blocks, a gzip header with a file name), round trips, and the
 * limits and errors java.util.zip shows on the JVM.
 */
class KotlinCompressionTest {
    private val nostr = "Nostr is a simple, open protocol that enables global, decentralized, and censorship-resistant social media. ".repeat(20)

    // zlib level 9, raw: one dynamic-Huffman block.
    private val raw9 =
        (
            "edcdc10dc3300805d055fe006e46c90ec4460d12010b3875fa768f727d97777a5640128494672b0ff866c30e2f9faea89b0a6c742927deea17e9c" +
                "0e2c956412a1f5e03640b3f488fbc65bf8253b2c80ae95348f1f0123a70f6d5575f7df5d5575f7f797d01"
        ).hexToByteArray()

    // zlib level 0, raw: one stored block.
    private val raw0 = "011200edff73746f72656420626c6f636b206279746573".hexToByteArray()

    private val zlib = "78dacb48cdc9c957a8cac94c0200159503e6".hexToByteArray()

    // Python's gzip, with FNAME "note.txt" and an mtime of 0.
    private val gz = "1f8b08080000000002ff6e6f74652e74787400cb38bc3227275f21bd2ab340e1d19cc900eb1f7c5f0f000000".hexToByteArray()

    private fun samples(): List<ByteArray> {
        val random = Random(42)
        return listOf(
            ByteArray(0),
            byteArrayOf(7),
            nostr.encodeToByteArray(),
            ByteArray(100_000) { 'a'.code.toByte() },
            random.nextBytes(70_000),
            ByteArray(50_000) { "abcd"[random.nextInt(4)].code.toByte() },
        )
    }

    @Test
    fun inflatesZlibVectors() {
        assertEquals(nostr, KotlinCompression.inflateRaw(raw9)!!.decodeToString())
        assertEquals("stored block bytes", KotlinCompression.inflateRaw(raw0)!!.decodeToString())
        assertEquals("héllo gzip ✓", KotlinCompression.gunzip(gz)!!.decodeToString())

        val inflater = KotlinZlibInflater()
        inflater.setInput(zlib, 0, zlib.size)
        val out = ByteArray(64)
        val n = inflater.inflate(out, 0, out.size)
        assertEquals("hello zlib", out.decodeToString(0, n))
        assertTrue(inflater.finished())
        assertEquals(zlib.size.toLong(), inflater.bytesRead())
    }

    @Test
    fun roundTrips() {
        for (data in samples()) {
            assertContentEquals(data, KotlinCompression.inflateRaw(KotlinCompression.deflateRaw(data)))
            assertContentEquals(data, KotlinCompression.gunzip(KotlinCompression.gzip(data)))
            val z = KotlinCompression.zlibDeflate(data)
            val inflater = KotlinZlibInflater()
            inflater.setInput(z, 0, z.size)
            val out = ByteArray(data.size + 1)
            var got = 0
            while (!inflater.finished()) got += inflater.inflate(out, got, out.size - got)
            assertEquals(data.size, got)
            assertContentEquals(data, out.copyOf(got))
        }
    }

    @Test
    fun compresses() {
        val repetitive = ByteArray(100_000) { 'a'.code.toByte() }
        assertTrue(KotlinCompression.deflateRaw(repetitive).size < 1_000)
        assertTrue(KotlinCompression.deflateRaw(nostr.encodeToByteArray()).size < 300)
        // Incompressible data goes out as stored blocks: 5 bytes of header per 64 KiB, as zlib does.
        val noise = Random(3).nextBytes(200_000)
        assertEquals(200_000 + 5 * 4, KotlinCompression.deflateRaw(noise).size)
        assertContentEquals(noise, KotlinCompression.inflateRaw(KotlinCompression.deflateRaw(noise)))
    }

    @Test
    fun zlibInflaterTakesInputInPiecesAndReportsWhatFollows() {
        val data = samples()[5]
        val trailer = byteArrayOf(1, 2, 3)
        val stream = KotlinCompression.zlibDeflate(data) + trailer
        val inflater = KotlinZlibInflater()
        assertTrue(inflater.needsInput())
        val out = ByteArray(data.size)
        var got = 0
        var fed = 0
        while (!inflater.finished()) {
            if (inflater.needsInput()) {
                val n = minOf(997, stream.size - fed)
                inflater.setInput(stream, fed, n)
                fed += n
            }
            got += inflater.inflate(out, got, minOf(4096, out.size - got))
        }
        assertContentEquals(data, out)
        assertEquals(trailer.size, inflater.remaining() + (stream.size - fed))
        assertEquals((stream.size - trailer.size).toLong(), inflater.bytesRead())

        inflater.reset()
        assertTrue(inflater.needsInput())
        assertFalse(inflater.finished())
    }

    @Test
    fun zlibInflaterKeepsWhatItHeldBackWhenTheCallerRefillsItsBuffer() {
        val data = samples()[5]
        val stream = KotlinCompression.zlibDeflate(data)
        val inflater = KotlinZlibInflater()
        // One buffer, refilled in place like GitPackReader's: a symbol cut at its end must survive.
        val buf = ByteArray(7)
        val out = ByteArray(data.size)
        var got = 0
        var fed = 0
        while (!inflater.finished()) {
            if (inflater.needsInput()) {
                buf.fill(0x55)
                val n = minOf(buf.size, stream.size - fed)
                stream.copyInto(buf, 0, fed, fed + n)
                inflater.setInput(buf, 0, n)
                fed += n
            }
            got += inflater.inflate(out, got, out.size - got)
        }
        assertContentEquals(data, out)
        assertEquals(stream.size.toLong(), inflater.bytesRead())
    }

    @Test
    fun limitsAndErrors() {
        val big = KotlinCompression.deflateRaw(ByteArray(1_000_000))
        assertNull(KotlinCompression.inflateRaw(big, maxBytes = 1000))
        assertNull(KotlinCompression.gunzip(KotlinCompression.gzip(ByteArray(1_000_000)), maxBytes = 1000))

        assertFailsWith<ZlibDataFormatException> { KotlinCompression.inflateRaw(raw9.copyOf(raw9.size / 2)) }
        assertFailsWith<EofException> { KotlinCompression.gunzip(gz.copyOf(gz.size - 4)) }
        assertFailsWith<ZlibDataFormatException> { KotlinCompression.inflateRaw(byteArrayOf(0x07)) }
        val corrupt = gz.copyOf().also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() }
        assertFailsWith<ZlibDataFormatException> { KotlinCompression.gunzip(corrupt) }
    }

    @Test
    fun aGzipMemberCannotReachBackIntoTheOneBefore() {
        // "xyz", then a member whose only symbol copies 3 bytes from 1 back: "zzz" if it could see "xyz".
        val twoMembers =
            (
                "1f8b08000000000002ffaba8ac020067ba8eeb03000000" +
                    "1f8b08000000000000ff030200ca3d27c303000000"
            ).hexToByteArray()
        val e = assertFailsWith<ZlibDataFormatException> { KotlinCompression.gunzip(twoMembers) }
        assertEquals("invalid distance too far back", e.message)
    }

    @Test
    fun zlibHeaderWithAWindowOver32KiBIsRejected() {
        // CINFO 8 (a 64 KiB window), which zlib refuses though the header passes its check bits.
        val stream = "881ccbc80400013b00d2".hexToByteArray()
        val inflater = KotlinZlibInflater()
        inflater.setInput(stream, 0, stream.size)
        val e = assertFailsWith<ZlibDataFormatException> { inflater.inflate(ByteArray(16), 0, 16) }
        assertEquals("invalid window size", e.message)
    }

    @Test
    fun checksums() {
        assertEquals(0x11E60398, adler32("Wikipedia".encodeToByteArray()))
        assertEquals(0xCBF43926.toInt(), crc32("123456789".encodeToByteArray()))
    }

    // Past zlib's 5552-byte block, where Adler-32's sums outgrow an Int. Values from Python's zlib.
    @Test
    fun checksumsOfLongInputs() {
        val pattern = ByteArray(100_000) { (it * 31 + 7).toByte() }
        assertEquals(0x76F5980F, adler32(pattern))
        assertEquals(0x92858800.toInt(), crc32(pattern))
        val ones = ByteArray(100_000) { 0xFF.toByte() }
        assertEquals(0x149A302C, adler32(ones))
        assertEquals(0x68C6CEC4, crc32(ones))
    }
}
