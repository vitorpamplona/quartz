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
package com.vitorpamplona.quartz.openfumes.priceReport.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["price", "regular", "2.899"]` or `["price", "diesel", "3.459", "cash"]`: one fuel grade a
 * reporter saw, in dollars per gallon with up to three decimals. A fourth element `cash` marks a
 * cash-only price; without it the price is the credit or posted one. Any other fourth element
 * makes the tag unreadable, as OpenFumes reads it.
 */
@Immutable
data class ReportedPriceTag(
    val fuel: String,
    /** Thousandths of a dollar: 2899 for "2.899" ([UsdAmount]). */
    val mills: Long,
    val payment: PaymentType = PaymentType.CREDIT,
) {
    fun grade() = FuelGrade.parse(fuel)

    fun amount() = UsdAmount.format(mills)

    fun toTagArray() = assemble(fuel, mills, payment)

    companion object {
        const val TAG_NAME = "price"
        private const val CASH = "cash"

        fun isTag(tag: Array<String>) = tag.has(2) && tag[0] == TAG_NAME

        fun parse(tag: Array<String>): ReportedPriceTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            val mills = UsdAmount.parseMills(tag[2]) ?: return null
            val payment =
                when {
                    !tag.has(3) -> PaymentType.CREDIT
                    tag[3] == CASH -> PaymentType.CASH
                    else -> return null
                }
            return ReportedPriceTag(tag[1], mills, payment)
        }

        fun assemble(
            fuel: String,
            mills: Long,
            payment: PaymentType = PaymentType.CREDIT,
        ) = if (payment == PaymentType.CASH) {
            arrayOf(TAG_NAME, fuel, UsdAmount.encode(mills), CASH)
        } else {
            arrayOf(TAG_NAME, fuel, UsdAmount.encode(mills))
        }

        fun assemble(price: ReportedPriceTag) = assemble(price.fuel, price.mills, price.payment)
    }
}
