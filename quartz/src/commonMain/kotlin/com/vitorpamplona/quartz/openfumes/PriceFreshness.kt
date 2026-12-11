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

import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * How OpenFumes labels a price by its age. The scorer does not store it: a reader works it out
 * from when the price was observed.
 */
enum class PriceFreshness {
    /** Shown as the price. */
    FRESH,

    /** Shown as the price with its age. */
    AGING,

    /** Shown greyed, with its age. */
    STALE,

    /** Too old to show: dashes. */
    EXPIRED,
    ;

    companion object {
        /** A gas price: fresh under a day, aging under three days, stale under 14 days, then expired. */
        fun ofFuel(
            observedAt: Long,
            now: Long = TimeUtils.now(),
        ) = of(now - observedAt, TimeUtils.ONE_DAY.toLong(), 3L * TimeUtils.ONE_DAY, 14L * TimeUtils.ONE_DAY)

        /** A charging price changes less often: fresh under 7 days, aging under 30, stale under 90, then expired. */
        fun ofCharging(
            observedAt: Long,
            now: Long = TimeUtils.now(),
        ) = of(now - observedAt, 7L * TimeUtils.ONE_DAY, 30L * TimeUtils.ONE_DAY, 90L * TimeUtils.ONE_DAY)

        private fun of(
            age: Long,
            fresh: Long,
            aging: Long,
            stale: Long,
        ) = when {
            age < fresh -> FRESH
            age < aging -> AGING
            age < stale -> STALE
            else -> EXPIRED
        }
    }
}
