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

/** A growable byte array: the inflater's output, which back-references read from. */
internal class ByteSink(
    initialCapacity: Int = 64,
) {
    var bytes = ByteArray(initialCapacity.coerceAtLeast(16))
        private set
    var size = 0
        private set

    private fun ensure(extra: Int) {
        val needed = size + extra
        if (needed > bytes.size) bytes = bytes.copyOf(maxOf(needed, bytes.size * 2))
    }

    fun add(b: Int) {
        ensure(1)
        bytes[size++] = b.toByte()
    }

    fun add(
        src: ByteArray,
        offset: Int,
        length: Int,
    ) {
        ensure(length)
        src.copyInto(bytes, size, offset, offset + length)
        size += length
    }

    /** Appends [length] bytes copied from [distance] bytes back; the ranges may overlap (a run). */
    fun copyBack(
        distance: Int,
        length: Int,
    ) {
        ensure(length)
        var from = size - distance
        repeat(length) { bytes[size++] = bytes[from++] }
    }

    /** Drops all but the last [n] bytes, moving them to the start. */
    fun keepLast(n: Int) {
        if (n >= size) return
        bytes.copyInto(bytes, 0, size - n, size)
        size = n
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)
}
