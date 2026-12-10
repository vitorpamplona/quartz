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
package com.vitorpamplona.quartz.openfumes.stationPrice.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.PriceFreshness
import com.vitorpamplona.quartz.openfumes.PriceSource
import com.vitorpamplona.quartz.openfumes.PriceStatus
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.arrayOfNotNull
import com.vitorpamplona.quartz.utils.ensure

/**
 * A station's current price for one fuel and payment type, as the scorer worked it out:
 * `["price", fuel, amount, "credit"|"cash", "reported"|"confirmed", observed_at, report id]`,
 * plus `receipt`, `photo` or `sign` at the end when the price was read from one.
 */
@Immutable
data class StationPriceTag(
    val fuel: String,
    val mills: Long,
    val payment: PaymentType,
    val status: PriceStatus,
    val observedAt: Long,
    /** The kind-1573 report the price came from. */
    val reportId: HexKey?,
    /** Where the price was read from; [PriceSource.NONE] when it was typed. */
    val source: PriceSource = PriceSource.NONE,
) {
    fun grade() = FuelGrade.parse(fuel)

    fun amount() = UsdAmount.format(mills)

    fun isConfirmed() = status == PriceStatus.CONFIRMED

    fun freshness(now: Long = TimeUtils.now()) = PriceFreshness.ofFuel(observedAt, now)

    fun toTagArray() = assemble(this)

    companion object {
        const val TAG_NAME = "price"

        fun isTag(tag: Array<String>) = tag.has(5) && tag[0] == TAG_NAME

        fun parse(tag: Array<String>): StationPriceTag? {
            ensure(tag.has(5)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            val mills = UsdAmount.parseMills(tag[2]) ?: return null
            val payment = PaymentType.parse(tag[3]) ?: return null
            val status = PriceStatus.parse(tag[4]) ?: return null
            val observedAt = tag[5].toLongOrNull() ?: return null
            val reportId = if (tag.has(6) && tag[6].length == 64) tag[6] else null
            val source = if (tag.has(7)) PriceSource.parse(tag[7]) ?: PriceSource.NONE else PriceSource.NONE
            return StationPriceTag(tag[1], mills, payment, status, observedAt, reportId, source)
        }

        /** The report id alone, for hint providers: no amount is parsed. */
        fun parseReportId(tag: Array<String>): HexKey? {
            ensure(tag.has(6)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[6].length == 64) { return null }
            return tag[6]
        }

        fun assemble(price: StationPriceTag) =
            arrayOfNotNull(
                TAG_NAME,
                price.fuel,
                UsdAmount.format(price.mills),
                price.payment.code,
                price.status.code,
                price.observedAt.toString(),
                price.reportId ?: "",
                price.source.takeIf { it != PriceSource.NONE }?.code,
            )
    }
}
