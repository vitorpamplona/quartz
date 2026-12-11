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
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.openfumes.WholeNumber
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["pump", "regular", "3.899", "credit", "3.099", "1796850000", "1"]`: a pump that showed the
 * first amount and charged the second, when that was last seen, and how many people reported it.
 * Ignore it once it is [MAX_AGE] old.
 */
@Immutable
data class PumpWarningTag(
    val fuel: String,
    val shownMills: Long,
    val payment: PaymentType,
    val chargedMills: Long,
    val lastSeen: Long,
    val reports: Int,
) {
    fun grade() = FuelGrade.parse(fuel)

    fun shown() = UsdAmount.format(shownMills)

    fun charged() = UsdAmount.format(chargedMills)

    fun isActive(now: Long = TimeUtils.now()) = now - lastSeen < MAX_AGE

    fun toTagArray() = assemble(this)

    companion object {
        const val TAG_NAME = "pump"

        /** A warning ends 7 days after it was last seen. */
        const val MAX_AGE = 7L * TimeUtils.ONE_DAY

        fun isTag(tag: Array<String>) = tag.has(6) && tag[0] == TAG_NAME

        fun parse(tag: Array<String>): PumpWarningTag? {
            ensure(tag.has(6)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            val shown = UsdAmount.parseMills(tag[2]) ?: return null
            val payment = PaymentType.parse(tag[3]) ?: return null
            val charged = UsdAmount.parseMills(tag[4]) ?: return null
            val lastSeen = WholeNumber.parse(tag[5]) ?: return null
            val reports = WholeNumber.parse(tag[6])?.takeIf { it <= Int.MAX_VALUE }?.toInt() ?: return null
            return PumpWarningTag(tag[1], shown, payment, charged, lastSeen, reports)
        }

        fun assemble(warning: PumpWarningTag) =
            arrayOf(
                TAG_NAME,
                warning.fuel,
                UsdAmount.encode(warning.shownMills),
                warning.payment.code,
                UsdAmount.encode(warning.chargedMills),
                WholeNumber.encode(warning.lastSeen, "last seen"),
                WholeNumber.encode(warning.reports.toLong(), "reports"),
            )
    }
}
