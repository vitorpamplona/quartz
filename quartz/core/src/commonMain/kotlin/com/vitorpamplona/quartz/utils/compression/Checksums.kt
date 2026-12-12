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

/** Adler-32 (RFC 1950), zlib's checksum, continuing from [initial], the checksum of the data before. */
@InternalQuartzApi
fun adler32(
    data: ByteArray,
    offset: Int = 0,
    length: Int = data.size,
    initial: Int = 1,
): Int {
    // Int, not Long, which Kotlin/JS emulates in software: 3800 bytes between modulos keep b
    // under 2^31 (zlib's NMAX, 5552, keeps it under 2^32, which overflows a signed Int).
    var a = initial and 0xFFFF
    var b = initial ushr 16
    var i = offset
    val end = offset + length
    while (i < end) {
        val stop = minOf(end, i + 3800)
        while (i < stop) {
            a += data[i++].toInt() and 0xFF
            b += a
        }
        a %= 65521
        b %= 65521
    }
    return (b shl 16) or a
}

private val CRC_TABLE =
    IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

/** CRC-32 (ISO 3309, the one gzip uses). */
@InternalQuartzApi
fun crc32(
    data: ByteArray,
    offset: Int = 0,
    length: Int = data.size,
): Int {
    var c = -1
    for (i in offset until offset + length) c = CRC_TABLE[(c xor data[i].toInt()) and 0xFF] xor (c ushr 8)
    return c.inv()
}
