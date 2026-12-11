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
package com.vitorpamplona.quartz.openfumes.stationPrice

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.PumpWarningTag
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.StationPriceTag
import com.vitorpamplona.quartz.openfumes.tags.rules
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes station price (kind 31573): the scorer's current prices for one gas station, one per
 * fuel and payment type. Addressable, `d` = the station's OpenStreetMap id, so the newest replaces
 * the older. Only the scorer's key publishes them; a reader trusts the scorer it chose, not any
 * author of this kind.
 *
 * Tags: `d`, `g`, a `price` per fuel and payment type ([StationPriceTag]), `pump` warnings
 * ([PumpWarningTag]) and `rules`.
 *
 * Not searchable: prices and ids.
 */
@Immutable
class FuelStationPriceEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    EventHintProvider {
    /** The station's OpenStreetMap id, such as `osm:node/123456789`: the `d` tag. */
    fun station() = dTag()

    fun geohash() = tags.getGeoHash()

    fun prices(): List<StationPriceTag> = tags.stationPrices()

    /** The price of [fuel] paid by [payment], or null when the station has none. */
    fun priceOf(
        fuel: String,
        payment: PaymentType = PaymentType.CREDIT,
    ): StationPriceTag? = tags.fastFirstNotNullOfOrNull { StationPriceTag.parseFor(it, fuel, payment) }

    fun pumpWarnings(): List<PumpWarningTag> = tags.pumpWarnings()

    /** The pump warnings seen within the last 7 days. */
    fun activePumpWarnings(now: Long = TimeUtils.now()): List<PumpWarningTag> = tags.fastMapNotNull { PumpWarningTag.parse(it)?.takeIf { warning -> warning.isActive(now) } }

    fun rules() = tags.rules()

    /** The kind-1573 reports the prices came from (the last slot of each `price`), in tag order. */
    fun reportIds(): List<HexKey> = tags.stationPriceReportIds()

    // A price names its report by id alone: there is no relay slot, so no hint.
    override fun eventHints(): List<EventIdHint> = emptyList()

    /** `SOURCE`: the reports each current price came from (`price`, last slot). */
    override fun linkedEventIds(): List<HexKey> = reportIds()

    companion object {
        const val KIND = 31573
        const val RULES_V1 = "v1"

        /** A station's prices in the shape the OpenFumes scorer writes. */
        fun build(
            station: String,
            geohash: String,
            prices: List<StationPriceTag>,
            pumpWarnings: List<PumpWarningTag> = emptyList(),
            rules: String = RULES_V1,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelStationPriceEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            dTag(station)
            stationGeohash(geohash)
            prices(prices)
            pumpWarnings(pumpWarnings)
            rules(rules)
            initializer()
        }
    }
}
