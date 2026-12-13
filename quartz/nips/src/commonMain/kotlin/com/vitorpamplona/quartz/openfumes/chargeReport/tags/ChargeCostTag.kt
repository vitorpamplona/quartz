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
package com.vitorpamplona.quartz.openfumes.chargeReport.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.utils.ensure

/** What a charging price is per. Tags keep the code as written; this names the known ones. */
enum class ChargeBasis(
    val code: String,
) {
    FREE("free"),
    KWH("kwh"),
    MINUTE("minute"),
    HOUR("hour"),

    /** A fee for each charge, added to the price. */
    SESSION("session"),
    ;

    /** Whether a price can be per this: kWh, minute or hour. */
    fun isPerUnit() = this == KWH || this == MINUTE || this == HOUR

    companion object {
        fun parse(code: String): ChargeBasis? = entries.firstOrNull { it.code == code }
    }
}

/**
 * `["cost", "free"]`, or `["cost", "kwh"|"minute"|"hour", "0.480"]` for the price and
 * `["cost", "session", "1.000"]` for a fee added to each charge. The price is what a driver
 * without a membership pays. Every amount is above zero: a zero price is `free`, and no fee is no
 * tag.
 */
@Immutable
data class ChargeCostTag(
    val basis: ChargeBasis,
    /** Thousandths of a dollar; null for [ChargeBasis.FREE]. */
    val mills: Long?,
) {
    fun amount() = mills?.let(UsdAmount::format)

    fun isFree() = basis == ChargeBasis.FREE

    fun isSessionFee() = basis == ChargeBasis.SESSION

    fun toTagArray() = if (basis == ChargeBasis.FREE) assembleFree() else assemble(basis, requireNotNull(mills) { "A $basis cost has an amount" })

    companion object {
        const val TAG_NAME = "cost"

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME && tag[1].isNotEmpty()

        fun parse(tag: Array<String>): ChargeCostTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            val basis = ChargeBasis.parse(tag[1]) ?: return null
            if (basis == ChargeBasis.FREE) return ChargeCostTag(basis, null)
            ensure(tag.has(2)) { return null }
            val mills = UsdAmount.parseMills(tag[2]) ?: return null
            ensure(mills > 0) { return null }
            return ChargeCostTag(basis, mills)
        }

        /** `["cost", "free"]`. */
        fun assembleFree() = arrayOf(TAG_NAME, ChargeBasis.FREE.code)

        /**
         * A price per kWh, minute or hour, or a [ChargeBasis.SESSION] fee. Throws
         * [IllegalArgumentException] for [ChargeBasis.FREE] (use [assembleFree]) and for an
         * amount that is not above zero.
         */
        fun assemble(
            basis: ChargeBasis,
            mills: Long,
        ): Array<String> {
            require(basis != ChargeBasis.FREE) { "A free charger has no amount: use assembleFree()" }
            require(mills > 0) { "A charging amount is above zero: $mills" }
            return arrayOf(TAG_NAME, basis.code, UsdAmount.encode(mills))
        }
    }
}
