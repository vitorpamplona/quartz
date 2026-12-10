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

    /**
     * "2.899" as 2899, "3" as 3000, "0.48" as 480. Null for anything but digits with an optional
     * dot and at most [MAX_DECIMALS] decimals: no sign, no exponent, no spaces.
     */
    fun parseMills(text: String): Long? {
        if (text.isEmpty() || text.length > 18) return null
        var whole = 0L
        var fraction = 0L
        var decimals = -1
        var digits = 0
        for (c in text) {
            when {
                c == '.' -> {
                    if (decimals >= 0) return null
                    decimals = 0
                }

                c in '0'..'9' -> {
                    digits++
                    if (decimals < 0) {
                        whole = whole * 10 + (c - '0')
                    } else {
                        decimals++
                        if (decimals > MAX_DECIMALS) return null
                        fraction = fraction * 10 + (c - '0')
                    }
                }

                else -> {
                    return null
                }
            }
        }
        if (digits == 0 || decimals == 0) return null
        var scale = 1L
        repeat(MAX_DECIMALS - maxOf(decimals, 0)) { scale *= 10 }
        return whole * 1000 + fraction * scale
    }

    /** 2899 as "2.899", 480 as "0.480": always three decimals, as the scorer writes them. */
    fun format(mills: Long): String {
        require(mills >= 0) { "An amount cannot be negative: $mills" }
        val fraction = (mills % 1000).toString().padStart(3, '0')
        return "${mills / 1000}.$fraction"
    }
}
