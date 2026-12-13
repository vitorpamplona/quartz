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

/**
 * OpenFumes writes every dollar amount as a decimal string with up to three decimals ("2.899",
 * "0.480", "1.000"). Floating point would round a price, so this reads one into thousandths of a
 * dollar ("mills") and writes it back.
 */
object UsdAmount {
    /** Most decimals an amount may carry. */
    const val MAX_DECIMALS = 3

    /** Most digits before the dot, as OpenFumes reads them. */
    const val MAX_WHOLE_DIGITS = 9

    /** The largest amount a reader accepts: $999,999,999.999. */
    const val MAX_MILLS = 999_999_999_999L

    /**
     * Two fuel prices are the same price when they differ by no more than this ($0.011), so 2.89
     * and 2.899 match. The scorer confirms prices and checks a pump against its receipt with it.
     */
    const val PUMP_MATCH_TOLERANCE_MILLS = 11L

    /** Whether [a] and [b] are the same fuel price: within [PUMP_MATCH_TOLERANCE_MILLS]. */
    fun matches(
        a: Long,
        b: Long,
    ): Boolean {
        val diff = a - b
        return diff in -PUMP_MATCH_TOLERANCE_MILLS..PUMP_MATCH_TOLERANCE_MILLS
    }

    /** Whether a writer may put [mills] in a tag: a reader takes back only 0 to [MAX_MILLS]. */
    fun isValid(mills: Long) = mills in 0..MAX_MILLS

    /**
     * "2.899" as 2899, "3" as 3000, "0.48" as 480. Null for anything but one to
     * [MAX_WHOLE_DIGITS] digits, then optionally a dot and one to [MAX_DECIMALS] digits: no sign,
     * no exponent, no spaces, no bare leading or trailing dot. Never throws.
     */
    fun parseMills(text: String): Long? {
        if (text.isEmpty() || text.length > MAX_WHOLE_DIGITS + 1 + MAX_DECIMALS) return null
        var whole = 0L
        var wholeDigits = 0
        var index = 0
        while (index < text.length && text[index] != '.') {
            val c = text[index]
            if (c !in '0'..'9') return null
            wholeDigits++
            if (wholeDigits > MAX_WHOLE_DIGITS) return null
            whole = whole * 10 + (c - '0')
            index++
        }
        if (wholeDigits == 0) return null
        var fraction = 0L
        var decimals = 0
        if (index < text.length) {
            // text[index] is the dot
            index++
            if (index == text.length) return null
            while (index < text.length) {
                val c = text[index]
                if (c !in '0'..'9') return null
                decimals++
                if (decimals > MAX_DECIMALS) return null
                fraction = fraction * 10 + (c - '0')
                index++
            }
        }
        var scale = 1L
        repeat(MAX_DECIMALS - decimals) { scale *= 10 }
        return whole * 1000 + fraction * scale
    }

    /**
     * 2899 as "2.899", 480 as "0.480": always three decimals, as the scorer writes them. Never
     * throws: a negative amount, which no reader produces, comes out with a minus sign.
     */
    fun format(mills: Long): String {
        val whole = mills / 1000
        val fraction = (mills % 1000).let { if (it < 0) -it else it }.toString().padStart(3, '0')
        return if (mills < 0 && whole == 0L) "-0.$fraction" else "$whole.$fraction"
    }

    /**
     * [format] for a writer: throws [IllegalArgumentException] unless [mills] is an amount a
     * reader takes back ([isValid]), so a builder never signs a tag nobody can read.
     */
    fun encode(mills: Long): String {
        require(isValid(mills)) { "Not an OpenFumes amount: $mills mills" }
        return format(mills)
    }
}
