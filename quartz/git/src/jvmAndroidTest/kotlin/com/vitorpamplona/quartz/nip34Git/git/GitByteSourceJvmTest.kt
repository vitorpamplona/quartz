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
package com.vitorpamplona.quartz.nip34Git.git

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The [asGitByteSource] and [asInputStream] adapters, through the expressions the deprecated
 * `PktLineCodec`, `PackfileStream` and `GitUploadPackV2` name as their `ReplaceWith`.
 */
class GitByteSourceJvmTest {
    /** A response that carries [pack] on sideband channel 1, with a progress line between its halves. */
    private fun fetchResponse(pack: ByteArray): ByteArray {
        val half = pack.size / 2
        // PktLineCodec.build's replacement.
        return ByteArrayOutputStream()
            .apply {
                write(PktLines.dataLine("acknowledgments\n"))
                write(PktLines.dataLine("ready\n"))
                write(PktLines.DELIM)
                write(PktLines.dataLine("packfile\n"))
                write(PktLines.dataLine(byteArrayOf(1) + pack.copyOfRange(0, half)))
                write(PktLines.dataLine(byteArrayOf(2) + "Counting objects\n".encodeToByteArray()))
                write(PktLines.dataLine(byteArrayOf(1) + pack.copyOfRange(half, pack.size)))
                write(PktLines.FLUSH)
            }.toByteArray()
    }

    @Test
    fun pktLinesReadFromAnInputStream() {
        val input = ByteArrayInputStream(PktLines.dataLine("hello\n") + PktLines.DELIM + PktLines.FLUSH)
        // PktLineCodec.read's replacement.
        assertEquals("hello", assertIs<PktLine.Data>(PktLines.read(input.asGitByteSource())).text())
        assertIs<PktLine.Delim>(PktLines.read(input.asGitByteSource()))
        assertIs<PktLine.Flush>(PktLines.read(input.asGitByteSource()))
        assertNull(PktLines.read(input.asGitByteSource()))
    }

    @Test
    fun packStreamedThroughTheAdapters() {
        val blob = GitObjectWriter.blob("streamed\n".encodeToByteArray())
        val pack = PackfileWriter.write(listOf(blob))
        var closed = false
        val response =
            object : ByteArrayInputStream(fetchResponse(pack)) {
                override fun close() {
                    closed = true
                }
            }

        // GitUploadPackV2.packStream's replacement.
        val stream = GitUploadPack.packSource(response.asGitByteSource()).asInputStream { response.close() }
        // PackfileStream.read's replacement.
        val objects = ArrayList<GitObject>()
        GitPackReader.read(stream.asGitByteSource(), Long.MAX_VALUE, GitPackReader.DEFAULT_RETAIN_BYTES, { _, _ -> }) { objects.add(it) }
        assertEquals(listOf(blob.oid), objects.map { it.oid })
        assertContentEquals(blob.data, objects.single().data)

        assertFalse(closed)
        stream.close()
        assertTrue(closed)
    }

    @Test
    fun theInputStreamReadsByteByByte() {
        val bytes = byteArrayOf(0, 1, -1, 127, -128)
        val stream = GitByteSource.of(bytes).asInputStream()
        assertEquals(bytes.size, stream.available())
        assertEquals(bytes.map { it.toInt() and 0xFF } + -1, List(bytes.size + 1) { stream.read() })
    }
}
