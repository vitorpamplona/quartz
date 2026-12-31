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
package com.vitorpamplona.quartz.nip99Classifieds.tags

import androidx.compose.runtime.Immutable

/** The billing periods Open Markets names, by the noun it says to write. */
enum class PricePeriod(
    val code: String,
) {
    HOUR("hour"),
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year"),
}

/** How often a price is charged: every [count] [period]s. */
@Immutable
data class PriceRecurrence(
    val count: Int,
    val period: PricePeriod,
) {
    companion object {
        private val ISO_DURATION = Regex("P(T?)([0-9]{1,4})([HDWMY])")

        /**
         * Reads the third value of a `price`: the nouns (`month`), Gamma's letters (`M`, which can only
         * be a month here) and ISO 8601 durations of one unit (`P1M`, `P2W`, `PT1H`). Null for
         * anything else, such as the "fixed", "request" or "hour, incall" sellers also write.
         */
        fun parse(frequency: String?): PriceRecurrence? {
            val text = frequency?.trim()?.uppercase() ?: return null
            when (text) {
                "HOUR", "H" -> return PriceRecurrence(1, PricePeriod.HOUR)
                "DAY", "D" -> return PriceRecurrence(1, PricePeriod.DAY)
                "WEEK", "W" -> return PriceRecurrence(1, PricePeriod.WEEK)
                "MONTH", "M" -> return PriceRecurrence(1, PricePeriod.MONTH)
                "YEAR", "Y" -> return PriceRecurrence(1, PricePeriod.YEAR)
            }
            val (time, digits, unit) = ISO_DURATION.matchEntire(text)?.destructured ?: return null
            val count = digits.toInt()
            if (count == 0) return null
            // ISO 8601 puts a `T` before hours and only before time units: `PT1M` is a minute, not a month.
            if (time.isNotEmpty() != (unit == "H")) return null
            val period =
                when (unit) {
                    "H" -> PricePeriod.HOUR
                    "D" -> PricePeriod.DAY
                    "W" -> PricePeriod.WEEK
                    "M" -> PricePeriod.MONTH
                    else -> PricePeriod.YEAR
                }
            return PriceRecurrence(count, period)
        }
    }
}
