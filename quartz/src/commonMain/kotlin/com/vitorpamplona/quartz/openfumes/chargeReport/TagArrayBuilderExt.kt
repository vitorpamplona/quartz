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
package com.vitorpamplona.quartz.openfumes.chargeReport

import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag
import com.vitorpamplona.quartz.openfumes.tags.ChargerTag
import com.vitorpamplona.quartz.openfumes.tags.CurrencyTag
import com.vitorpamplona.quartz.openfumes.tags.ObservedAtTag
import com.vitorpamplona.quartz.openfumes.tags.SpeedTag

fun TagArrayBuilder<ChargingPriceReportEvent>.charger(chargerId: String) = addUnique(ChargerTag.assemble(chargerId))

fun TagArrayBuilder<ChargingPriceReportEvent>.chargerGeohash(geohash: String) = addUnique(GeoHashTag.assembleSingle(geohash))

fun TagArrayBuilder<ChargingPriceReportEvent>.observedAt(time: Long) = addUnique(ObservedAtTag.assemble(time))

fun TagArrayBuilder<ChargingPriceReportEvent>.speed(speed: ChargerSpeed) = addUnique(SpeedTag.assemble(speed.code))

fun TagArrayBuilder<ChargingPriceReportEvent>.freeCost() = addUnique(ChargeCostTag.assembleFree())

/** The price per kWh, minute or hour. Throws [IllegalArgumentException] for any other basis or an amount not above zero. */
fun TagArrayBuilder<ChargingPriceReportEvent>.cost(
    basis: ChargeBasis,
    mills: Long,
): TagArrayBuilder<ChargingPriceReportEvent> {
    require(basis.isPerUnit()) { "A charging price is per kWh, minute or hour, not $basis" }
    return add(ChargeCostTag.assemble(basis, mills))
}

/** The fee added to each charge, above zero. */
fun TagArrayBuilder<ChargingPriceReportEvent>.sessionFee(mills: Long) = add(ChargeCostTag.assemble(ChargeBasis.SESSION, mills))

fun TagArrayBuilder<ChargingPriceReportEvent>.currency(code: String) = addUnique(CurrencyTag.assemble(code))
