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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.openfumes.PriceSource
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PriceEvidenceTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PumpReadingTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.tags.currency
import com.vitorpamplona.quartz.openfumes.tags.observedAt
import com.vitorpamplona.quartz.openfumes.tags.station
import com.vitorpamplona.quartz.openfumes.tags.unit
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes fuel price report (kind 1573): what one driver saw at one gas station, one `price`
 * per fuel grade. Signed by the reporter; `content` is empty. The OpenFumes scorer reads these
 * and publishes the station's current price ([com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent])
 * and points awards.
 *
 * Tags: `station` (OpenStreetMap id), `g` (six-character geohash), `observed_at`, one or more
 * `price`, `currency` = USD, `unit` = gal, `evidence`, optional `pump` readings, `alt` and `client`.
 *
 * Not searchable: prices and ids, no text a person would search for.
 */
@Immutable
class FuelPriceReportEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig) {
    /** The station's OpenStreetMap id, such as `osm:node/123456789`. */
    fun station() = tags.station()

    /** The station's six-character geohash (`g`). */
    fun geohash() = tags.getGeoHash()

    /** When the reporter saw the prices; [createdAt] when the tag is missing. */
    fun observedAt() = tags.observedAt() ?: createdAt

    fun prices(): List<ReportedPriceTag> = tags.reportedPrices()

    fun currency() = tags.currency()

    fun unit() = tags.unit()

    fun evidence(): List<PriceEvidenceTag> = tags.priceEvidence()

    /** Where the price of [fuel] came from: [PriceSource.NONE] when it was typed. */
    fun sourceOf(fuel: String): PriceSource = evidence().firstOrNull { fuel in it.fuels }?.priceSource() ?: PriceSource.NONE

    fun pumpReadings(): List<PumpReadingTag> = tags.pumpReadings()

    fun alt() = tags.fastFirstNotNullOfOrNull(AltTag::parse)

    /**
     * Whether the report has what OpenFumes v1 requires: a station, a geohash, an observation
     * time, at least one price, USD per gallon and an evidence tag. The scorer drops the rest.
     */
    fun isWellFormed() =
        station() != null &&
            geohash() != null &&
            tags.observedAt() != null &&
            prices().isNotEmpty() &&
            currency() == CURRENCY &&
            unit() == UNIT &&
            evidence().isNotEmpty()

    companion object {
        const val KIND = 1573
        const val CURRENCY = "USD"
        const val UNIT = "gal"

        /**
         * A report in the shape the OpenFumes web app writes. Empty [evidence] writes
         * `["evidence", "none"]`: every price was typed. The app also tags `["client", "openfumes"]`;
         * a caller adds its own `client` in [initializer].
         */
        fun build(
            station: String,
            geohash: String,
            prices: List<ReportedPriceTag>,
            observedAt: Long,
            evidence: List<PriceEvidenceTag> = emptyList(),
            pumpReadings: List<PumpReadingTag> = emptyList(),
            alt: String? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelPriceReportEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            station(station)
            stationGeohash(geohash)
            observedAt(observedAt)
            prices(prices)
            currency(CURRENCY)
            unit(UNIT)
            evidence(evidence)
            pumpReadings(pumpReadings)
            alt?.let { alt(it) }
            initializer()
        }
    }
}
