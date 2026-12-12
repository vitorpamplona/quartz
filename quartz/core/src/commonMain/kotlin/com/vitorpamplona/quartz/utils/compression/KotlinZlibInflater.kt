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

import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.quartz.utils.ZlibDataFormatException

/**
 * A zlib stream inflater with java.util.zip.Inflater's incremental interface, on [RawInflate]:
 * Quartz's ZlibInflater on targets with no zlib (the web).
 *
 * It streams: each [inflate] decodes about as much as the caller asked for into a window that
 * keeps the last 32 KiB for back-references, reading the array given to [setInput] in place.
 * [remaining] is what was given and not read: past a finished stream, where the next data starts.
 */
@InternalQuartzApi
class KotlinZlibInflater {
    private val window = ByteSink(INITIAL_WINDOW)
    private var raw = RawInflate(window)

    // Where the bytes not handed out yet start in the window, and how far the checksum covers it.
    private var outPos = 0
    private var checked = 0
    private var adler = 1
    private var phase = HEADER

    // Bytes given to setInput, less the ones a later setInput replaced unread.
    private var given = 0L
    private var dictionary = false

    fun setInput(
        input: ByteArray,
        offset: Int,
        length: Int,
    ) {
        given += length - raw.remaining()
        raw.setInput(input, offset, length)
    }

    fun inflate(
        out: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (outPos == window.size) decode(length)
        val n = minOf(length, window.size - outPos)
        window.bytes.copyInto(out, offset, outPos, outPos + n)
        outPos += n
        return n
    }

    /** Decodes about [wanted] more bytes into the window, reading the header and trailer around them. */
    private fun decode(wanted: Int) {
        if (phase == HEADER) {
            val header = raw.takeAligned(2) ?: return
            val cmf = header[0].toInt() and 0xFF
            val flg = header[1].toInt() and 0xFF
            if (cmf and 0x0F != 8 || (cmf shl 8 or flg) % 31 != 0) throw ZlibDataFormatException("incorrect header check")
            if (cmf ushr 4 > 7) throw ZlibDataFormatException("invalid window size")
            if (flg and 0x20 != 0) {
                dictionary = true
                phase = DONE
                return
            }
            phase = BODY
        }
        if (phase == BODY) {
            // Everything was handed out: keep only what back-references can reach, once the dead
            // prefix is big enough that the 32 KiB copy stays a small share of what was decoded.
            if (window.size - WINDOW >= maxOf(wanted, COMPACT_AT)) {
                window.keepLast(WINDOW)
                outPos = window.size
                checked = window.size
            }
            // At least one byte, so a call for none still reads up to the stream's end and trailer.
            val target = if (wanted > Int.MAX_VALUE - window.size - 1) Int.MAX_VALUE else window.size + maxOf(wanted, 1)
            raw.inflate(target)
            adler = adler32(window.bytes, checked, window.size - checked, adler)
            checked = window.size
            if (!raw.finished) return
            phase = TRAILER
        }
        if (phase == TRAILER) {
            val trailer = raw.takeAligned(4) ?: return
            if (KotlinCompression.intBigEndian(trailer, 0) != adler) throw ZlibDataFormatException("incorrect data check")
            phase = DONE
        }
    }

    fun finished(): Boolean = phase == DONE && !dictionary && outPos == window.size

    // While decoded output waits to be handed out, more input isn't what the caller lacks.
    fun needsInput(): Boolean = !dictionary && outPos == window.size && raw.remaining() == 0

    fun needsDictionary(): Boolean = dictionary

    fun bytesRead(): Long = given - raw.remaining()

    fun remaining(): Int = raw.remaining()

    fun reset() {
        window.keepLast(0)
        raw = RawInflate(window)
        outPos = 0
        checked = 0
        adler = 1
        phase = HEADER
        given = 0
        dictionary = false
    }

    fun end() = reset()

    private companion object {
        const val WINDOW = 32 * 1024
        const val INITIAL_WINDOW = 64 * 1024
        const val COMPACT_AT = 8 * WINDOW

        const val HEADER = 0
        const val BODY = 1
        const val TRAILER = 2
        const val DONE = 3
    }
}
