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
package com.vitorpamplona.quartz.openfumes.tags

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.PaymentType

// Readers shared by the OpenFumes kinds. Each kind's own writers live in its package, typed to it.

fun TagArray.station() = fastFirstNotNullOfOrNull(StationTag::parse)

fun TagArray.charger() = fastFirstNotNullOfOrNull(ChargerTag::parse)

fun TagArray.fuel() = fastFirstNotNullOfOrNull(FuelTag::parse)

fun TagArray.fuelGrade() = fuel()?.let(FuelGrade::parse)

fun TagArray.rules() = fastFirstNotNullOfOrNull(RulesTag::parse)

fun TagArray.currency() = fastFirstNotNullOfOrNull(CurrencyTag::parse)

fun TagArray.unit() = fastFirstNotNullOfOrNull(UnitTag::parse)

fun TagArray.payment() = fastFirstNotNullOfOrNull(PaymentTag::parse)

/**
 * The payment an award is for: [PaymentType.CREDIT] without a `payment` tag, the tagged type
 * otherwise, and null when the tag names an unknown one.
 */
fun TagArray.paymentType(): PaymentType? {
    val code = payment() ?: return PaymentType.CREDIT
    return PaymentType.parse(code)
}

fun TagArray.speed() = fastFirstNotNullOfOrNull(SpeedTag::parse)

fun TagArray.chargerSpeed() = speed()?.let(ChargerSpeed::parse)

fun TagArray.observedAt() = fastFirstNotNullOfOrNull(ObservedAtTag::parse)

fun TagArray.satsAmount() = fastFirstNotNullOfOrNull(SatsAmountTag::parse)
