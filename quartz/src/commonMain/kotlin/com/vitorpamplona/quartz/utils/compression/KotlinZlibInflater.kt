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
 * A zlib stream inflater with java.util.zip.Inflater's incremental interface, on [RawInflate]:
 * Quartz's ZlibInflater on targets with no zlib (the web).
 *
 * [RawInflate] decodes a whole stream, so this keeps every byte it is given and decodes again
 * each time new input arrives, until the stream ends; then it hands the output out. Each call to
 * [setInput] while the stream is incomplete takes all of it ([needsInput] stays true until then),
 * and once the stream has ended, [remaining] is what was given past its end.
 */
internal class KotlinZlibInflater {
    private var input = ByteSink(1024)
    private var fresh = false
    private var output: ByteArray? = null
    private var outPos = 0
    private var streamEnd = 0
    private var dictionary = false

    fun setInput(
        input: ByteArray,
        offset: Int,
        length: Int,
    ) {
        this.input.add(input, offset, length)
        fresh = true
    }

    fun inflate(
        out: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (output == null && fresh) decode()
        val decoded = output ?: return 0
        val n = minOf(length, decoded.size - outPos)
        decoded.copyInto(out, offset, outPos, outPos + n)
        outPos += n
        return n
    }

    private fun decode() {
        fresh = false
        val bytes = input.bytes
        val size = input.size
        if (size < 2) return
        val cmf = bytes[0].toInt() and 0xFF
        val flg = bytes[1].toInt() and 0xFF
        if (cmf and 0x0F != 8 || (cmf shl 8 or flg) % 31 != 0) throw ZlibDataFormatException("incorrect header check")
        if (flg and 0x20 != 0) {
            dictionary = true
            return
        }
        val sink = ByteSink(size * 2)
        val end =
            try {
                RawInflate(bytes, 2, size, sink).inflate()
            } catch (e: RawInflate.Truncated) {
                return
            }
        if (end + 4 > size) return
        if (KotlinCompression.intBigEndian(bytes, end) != adler32(sink.bytes, 0, sink.size)) throw ZlibDataFormatException("incorrect data check")
        streamEnd = end + 4
        output = sink.toByteArray()
    }

    fun finished(): Boolean = output.let { it != null && outPos == it.size }

    // While decoded output waits to be handed out, more input isn't what the caller lacks.
    fun needsInput(): Boolean = output.let { if (it != null) outPos == it.size && remaining() == 0 else !fresh && !dictionary }

    fun needsDictionary(): Boolean = dictionary

    fun bytesRead(): Long = if (output != null) streamEnd.toLong() else input.size.toLong()

    fun remaining(): Int = if (output != null) input.size - streamEnd else 0

    fun reset() {
        input = ByteSink(1024)
        fresh = false
        output = null
        outPos = 0
        streamEnd = 0
        dictionary = false
    }

    fun end() = reset()
}
