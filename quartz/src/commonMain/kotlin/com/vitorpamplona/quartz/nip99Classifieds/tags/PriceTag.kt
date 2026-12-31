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

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.arrayOfNotNull
import com.vitorpamplona.quartz.utils.ensure

data class PriceTag(
    val amount: String,
    val currency: String?,
    val frequency: String?,
) {
    /** Whether [amount] is what the spec takes: a non-negative decimal, with no sign, exponent or separator. */
    fun hasValidAmount(): Boolean = DECIMAL.matches(amount)

    /**
     * Whether [currency] is written as the spec asks: there is one, and a fiat code is in capitals. A
     * lower-case code can only mean one thing and still prices the listing; `sats` is not fiat.
     */
    fun hasValidCurrency(): Boolean {
        val code = currency?.trim().orEmpty()
        if (code.isEmpty()) return false
        val looksIso = code.length == 3 && code.all { it in 'a'..'z' || it in 'A'..'Z' }
        return !looksIso || code == code.uppercase() || code.uppercase() in BITCOIN_CODES
    }

    /** How often it is charged; null for a one-time price and for a [frequency] that names no period. */
    fun recurrence(): PriceRecurrence? = PriceRecurrence.parse(frequency)

    fun toTagArray() = assemble(amount, currency, frequency)

    companion object {
        fun recurring(
            amount: String,
            currency: String,
            period: PricePeriod,
        ) = PriceTag(amount, currency, period.code)

        const val TAG_NAME = "price"

        private val BITCOIN_CODES = setOf("SAT", "BTC")

        fun parse(tag: Array<String>): PriceTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            return PriceTag(tag[1], tag.getOrNull(2), tag.getOrNull(3))
        }

        fun assemble(
            amount: String,
            currency: String?,
            frequency: String?,
        ) = arrayOfNotNull(TAG_NAME, amount, currency, frequency)
    }
}
