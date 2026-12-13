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
package com.vitorpamplona.quartz.openfumes

import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The whole numbers OpenFumes writes (times, points, sats, counts): `0`, or up to 15 digits with
 * no leading zero, no sign and no spaces, as its reference parser reads them.
 */
internal object WholeNumber {
    private const val MAX_DIGITS = 15

    /** The largest value a reader takes back. */
    const val MAX = 999_999_999_999_999L

    /** The number, or null for anything else. Never throws. */
    fun parse(text: String): Long? {
        if (text.isEmpty() || text.length > MAX_DIGITS) return null
        if (text.length > 1 && text[0] == '0') return null
        var value = 0L
        for (c in text) {
            if (c !in '0'..'9') return null
            value = value * 10 + (c - '0')
        }
        return value
    }

    fun isValid(value: Long) = value in 0..MAX

    /** For a writer: throws [IllegalArgumentException] unless a reader takes [value] back. */
    fun encode(
        value: Long,
        what: String,
    ): String {
        require(isValid(value)) { "$what is not a whole number OpenFumes reads: $value" }
        return value.toString()
    }
}

/** The six-character geohash OpenFumes puts in `g`: the base-32 geohash alphabet, no `a`, `i`, `l` or `o`. */
internal fun isSixCharGeohash(geohash: String): Boolean {
    if (geohash.length != 6) return false
    for (c in geohash) {
        val ok = c in '0'..'9' || (c in 'b'..'z' && c != 'i' && c != 'l' && c != 'o')
        if (!ok) return false
    }
    return true
}

/** The value of the only tag named [name] with a value, or null when there is none or more than one. */
internal fun TagArray.onlyValue(name: String): String? {
    var found: String? = null
    var count = 0
    for (tag in this) {
        if (tag.isNotEmpty() && tag[0] == name) {
            count++
            if (count > 1) return null
            found = if (tag.size > 1) tag[1] else null
        }
    }
    return found
}
