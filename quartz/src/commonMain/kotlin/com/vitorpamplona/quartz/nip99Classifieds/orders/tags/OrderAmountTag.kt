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
package com.vitorpamplona.quartz.nip99Classifieds.orders.tags

import com.vitorpamplona.quartz.nip99Classifieds.toDigitsLongOrNull

/** `["amount", <sats>]`: whole satoshis, whatever currency the listing is priced in. */
class OrderAmountTag {
    companion object {
        const val TAG_NAME = "amount"

        /** Every bitcoin there will be. More is not an amount, and its millisats would overflow. */
        private const val MAX_SATS = 21_000_000L * 100_000_000L

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** Null for a sign, a decimal point, an exponent or anything else that is not digits. */
        fun parse(tag: Array<String>): Long? = tag.valueOf(TAG_NAME)?.toDigitsLongOrNull()?.takeIf { it <= MAX_SATS }

        fun assemble(sats: Long): Array<String> {
            require(sats in 0..MAX_SATS) { "Not an amount in sats: $sats" }
            return arrayOf(TAG_NAME, sats.toString())
        }
    }
}
