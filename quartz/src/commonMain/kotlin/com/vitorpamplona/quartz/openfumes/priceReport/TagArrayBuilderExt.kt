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
package com.vitorpamplona.quartz.openfumes.priceReport

import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PriceEvidenceTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PumpReadingTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.tags.CurrencyTag
import com.vitorpamplona.quartz.openfumes.tags.ObservedAtTag
import com.vitorpamplona.quartz.openfumes.tags.StationTag
import com.vitorpamplona.quartz.openfumes.tags.UnitTag

fun TagArrayBuilder<FuelPriceReportEvent>.station(stationId: String) = addUnique(StationTag.assemble(stationId))

/** One `g` with the station's six-character geohash, as OpenFumes writes it (not a prefix ladder). */
fun TagArrayBuilder<FuelPriceReportEvent>.stationGeohash(geohash: String) = addUnique(GeoHashTag.assembleSingle(geohash))

fun TagArrayBuilder<FuelPriceReportEvent>.observedAt(time: Long) = addUnique(ObservedAtTag.assemble(time))

fun TagArrayBuilder<FuelPriceReportEvent>.prices(prices: List<ReportedPriceTag>) = addAll(prices.map(ReportedPriceTag::assemble))

fun TagArrayBuilder<FuelPriceReportEvent>.currency(code: String) = addUnique(CurrencyTag.assemble(code))

fun TagArrayBuilder<FuelPriceReportEvent>.unit(code: String) = addUnique(UnitTag.assemble(code))

/** The `evidence` tags, or `["evidence", "none"]` when [evidence] is empty (every price typed). */
fun TagArrayBuilder<FuelPriceReportEvent>.evidence(evidence: List<PriceEvidenceTag>) =
    if (evidence.isEmpty()) {
        addUnique(PriceEvidenceTag.assembleTyped())
    } else {
        addAll(evidence.map(PriceEvidenceTag::toTagArray))
    }

fun TagArrayBuilder<FuelPriceReportEvent>.pumpReadings(readings: List<PumpReadingTag>) = addAll(readings.map(PumpReadingTag::toTagArray))
