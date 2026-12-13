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
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.OsmStationId
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.PriceSource
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.openfumes.WholeNumber
import com.vitorpamplona.quartz.openfumes.isSixCharGeohash
import com.vitorpamplona.quartz.openfumes.onlyValue
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PriceEvidenceTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PumpReadingTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.tags.CurrencyTag
import com.vitorpamplona.quartz.openfumes.tags.ObservedAtTag
import com.vitorpamplona.quartz.openfumes.tags.StationTag
import com.vitorpamplona.quartz.openfumes.tags.UnitTag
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
    fun sourceOf(fuel: String): PriceSource = tags.fastFirstNotNullOfOrNull(PriceEvidenceTag::parseSourceFor, fuel)?.let(PriceSource::parse) ?: PriceSource.NONE

    fun pumpReadings(): List<PumpReadingTag> = tags.pumpReadings()

    fun alt() = tags.fastFirstNotNullOfOrNull(AltTag::parse)

    /**
     * The pumps this report says showed one price and charged another. For each `pump` reading of
     * a fuel whose evidence is a `receipt`, a mismatch when the reading matches none of that fuel's
     * prices within [UsdAmount.PUMP_MATCH_TOLERANCE_MILLS]; it is compared to the credit price
     * when the receipt gave both. Readings of fuels without a receipt, or without a price, are
     * skipped. Empty for most reports, and then allocates nothing.
     */
    fun pumpMismatches(): List<PumpMismatch> {
        var out: ArrayList<PumpMismatch>? = null
        for (tag in tags) {
            val reading = PumpReadingTag.parse(tag) ?: continue
            if (sourceOf(reading.fuel) != PriceSource.RECEIPT) continue
            var charged: Long? = null
            var chargedIsCredit = false
            var matched = false
            for (priceTag in tags) {
                val price = ReportedPriceTag.parse(priceTag) ?: continue
                if (price.fuel != reading.fuel) continue
                if (UsdAmount.matches(price.mills, reading.mills)) {
                    matched = true
                    break
                }
                val isCredit = price.payment == PaymentType.CREDIT
                if (charged == null || (isCredit && !chargedIsCredit)) {
                    charged = price.mills
                    chargedIsCredit = isCredit
                }
            }
            if (matched || charged == null) continue
            val mismatches = out ?: ArrayList<PumpMismatch>(2).also { out = it }
            mismatches.add(PumpMismatch(reading.fuel, reading.mills, charged))
        }
        return out ?: emptyList()
    }

    /**
     * Whether the report is one OpenFumes v1 reads, as its reference parser checks it: one
     * `station` with an OpenStreetMap id ([OsmStationId.isValid]), one six-character geohash, one
     * `observed_at`, one `currency` USD and one `unit` gal; at least one `price`, each with a known
     * [FuelGrade], an amount and nothing but `cash` in its fourth slot, and one per fuel and
     * payment; the `evidence` tags, either one `["evidence", "none"]` or `receipt`, `photo` or
     * `sign` tags naming known fuels that have a price, no fuel twice; and `pump` readings only
     * for fuels with a receipt, one per fuel. The scorer drops the rest. Allocates no list.
     */
    fun isWellFormed(): Boolean {
        val station = tags.onlyValue(StationTag.TAG_NAME) ?: return false
        if (!OsmStationId.isValid(station)) return false
        val geohash = tags.onlyValue(GeoHashTag.TAG_NAME) ?: return false
        if (!isSixCharGeohash(geohash)) return false
        val observedAt = tags.onlyValue(ObservedAtTag.TAG_NAME) ?: return false
        if (WholeNumber.parse(observedAt) == null) return false
        if (tags.onlyValue(CurrencyTag.TAG_NAME) != CURRENCY) return false
        if (tags.onlyValue(UnitTag.TAG_NAME) != UNIT) return false

        // One bit per fuel (by FuelGrade ordinal), or per fuel and payment for prices.
        var pricedLines = 0
        var pricedFuels = 0
        var evidenced = 0
        var receipts = 0
        var pumped = 0
        var evidenceTags = 0
        var typed = false
        for (tag in tags) {
            if (tag.isEmpty()) continue
            when (tag[0]) {
                ReportedPriceTag.TAG_NAME -> {
                    val price = ReportedPriceTag.parse(tag) ?: return false
                    val grade = FuelGrade.parse(price.fuel) ?: return false
                    val line = 1 shl (grade.ordinal * 2 + price.payment.ordinal)
                    if (pricedLines and line != 0) return false
                    pricedLines = pricedLines or line
                    pricedFuels = pricedFuels or (1 shl grade.ordinal)
                }

                PriceEvidenceTag.TAG_NAME -> {
                    evidenceTags++
                    if (tag.size < 2) return false
                    if (tag[1] == PriceSource.NONE.code) {
                        typed = true
                        continue
                    }
                    val source = PriceSource.parseEvidence(tag[1]) ?: return false
                    if (tag.size < 3) return false
                    for (i in 2 until tag.size) {
                        val fuel = 1 shl (FuelGrade.parse(tag[i]) ?: return false).ordinal
                        if (evidenced and fuel != 0) return false
                        evidenced = evidenced or fuel
                        if (source == PriceSource.RECEIPT) receipts = receipts or fuel
                    }
                }

                PumpReadingTag.TAG_NAME -> {
                    val reading = PumpReadingTag.parse(tag) ?: return false
                    val fuel = 1 shl (FuelGrade.parse(reading.fuel) ?: return false).ordinal
                    if (pumped and fuel != 0) return false
                    pumped = pumped or fuel
                }
            }
        }
        if (pricedLines == 0 || evidenceTags == 0) return false
        if (typed && evidenceTags != 1) return false
        if (evidenced and pricedFuels.inv() != 0) return false
        return pumped and receipts.inv() == 0
    }

    companion object {
        const val KIND = 1573
        const val CURRENCY = "USD"
        const val UNIT = "gal"

        /**
         * A report in the shape the OpenFumes web app writes. Empty [evidence] writes
         * `["evidence", "none"]`: every price was typed. The app also tags `["client", "openfumes"]`;
         * a caller adds its own `client` in [initializer]. Throws [IllegalArgumentException] for
         * no [prices] or a tag no reader takes back (an amount out of range, unknown evidence).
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
        ): EventTemplate<FuelPriceReportEvent> {
            require(prices.isNotEmpty()) { "A report has at least one price" }
            return eventTemplate(KIND, "", createdAt) {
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
}
