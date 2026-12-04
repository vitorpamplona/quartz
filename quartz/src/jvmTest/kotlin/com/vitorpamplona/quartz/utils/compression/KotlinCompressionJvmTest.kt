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

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

/** The pure-Kotlin codec against java.util.zip, both ways, on inputs of every shape. */
class KotlinCompressionJvmTest {
    private fun inputs(): List<ByteArray> {
        val random = Random(7)
        return (0 until 40).map { i ->
            val size = random.nextInt(0, 200_000)
            when (i % 4) {
                0 -> random.nextBytes(size)
                1 -> ByteArray(size) { "nostr relay event "[random.nextInt(18)].code.toByte() }
                2 -> ByteArray(size) { (it / 1000).toByte() }
                else -> ByteArray(size) { if (random.nextInt(10) == 0) random.nextInt().toByte() else 'x'.code.toByte() }
            }
        }
    }

    private fun javaDeflate(
        data: ByteArray,
        level: Int,
        nowrap: Boolean,
    ): ByteArray {
        val deflater = Deflater(level, nowrap)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return out.toByteArray()
    }

    private fun javaInflate(
        data: ByteArray,
        nowrap: Boolean,
    ): ByteArray {
        val inflater = Inflater(nowrap)
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && inflater.needsInput()) error("truncated")
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    @Test
    fun javaReadsOurs() {
        for (data in inputs()) {
            assertContentEquals(data, javaInflate(KotlinCompression.deflateRaw(data), nowrap = true))
            assertContentEquals(data, javaInflate(KotlinCompression.zlibDeflate(data), nowrap = false))
            assertContentEquals(data, GZIPInputStream(KotlinCompression.gzip(data).inputStream()).readBytes())
        }
    }

    @Test
    fun weReadJavas() {
        for (data in inputs()) {
            for (level in listOf(0, 1, 6, 9)) {
                assertContentEquals(data, KotlinCompression.inflateRaw(javaDeflate(data, level, nowrap = true)))
            }
            val gz = ByteArrayOutputStream().also { bos -> GZIPOutputStream(bos).use { it.write(data) } }.toByteArray()
            assertContentEquals(data, KotlinCompression.gunzip(gz))
            val z = javaDeflate(data, 6, nowrap = false)
            val inflater = KotlinZlibInflater()
            inflater.setInput(z, 0, z.size)
            val out = ByteArray(data.size)
            var got = 0
            while (!inflater.finished()) got += inflater.inflate(out, got, out.size - got)
            assertContentEquals(data, out)
        }
    }
}
