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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.PriceFreshness
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag
import com.vitorpamplona.quartz.openfumes.tags.charger
import com.vitorpamplona.quartz.openfumes.tags.chargerSpeed
import com.vitorpamplona.quartz.openfumes.tags.currency
import com.vitorpamplona.quartz.openfumes.tags.observedAt
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes charging price (kind 1579): what charging costs at one public charger, at its fast or
 * its slow chargers, for a driver without a membership. Signed by the reporter.
 *
 * Tags: `charger` (`afdc:<id>`), `g`, `observed_at`, `speed`, one `cost` (`free`, or per `kwh`,
 * `minute` or `hour`) and at most one `["cost", "session", amount]` fee, `currency` = USD,
 * `client` and `alt`.
 *
 * Not searchable: a price and ids.
 */
@Immutable
class ChargingPriceReportEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig) {
    /** The charger's id in the Department of Energy list, such as `afdc:123456`. */
    fun charger() = tags.charger()

    fun geohash() = tags.getGeoHash()

    /** When the reporter saw the price; [createdAt] when the tag is missing. */
    fun observedAt() = tags.observedAt() ?: createdAt

    fun speed(): ChargerSpeed? = tags.chargerSpeed()

    fun costs(): List<ChargeCostTag> = tags.chargeCosts()

    /** The price itself: free, or per kWh, minute or hour. */
    fun price(): ChargeCostTag? = costs().firstOrNull { !it.isSessionFee() }

    /** The fee added to each charge, or null when there is none. */
    fun sessionFee(): ChargeCostTag? = costs().firstOrNull { it.isSessionFee() }

    fun isFree() = price()?.isFree() == true

    fun currency() = tags.currency()

    fun freshness(now: Long = TimeUtils.now()) = PriceFreshness.ofCharging(observedAt(), now)

    fun alt() = tags.fastFirstNotNullOfOrNull(AltTag::parse)

    companion object {
        const val KIND = 1579
        const val CURRENCY = "USD"

        /**
         * A report in the shape the OpenFumes web app writes. [mills] is null for a free charger;
         * [sessionFeeMills] adds a fee for each charge.
         */
        fun build(
            charger: String,
            geohash: String,
            speed: ChargerSpeed,
            basis: ChargeBasis,
            mills: Long?,
            observedAt: Long,
            sessionFeeMills: Long? = null,
            alt: String? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ChargingPriceReportEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            charger(charger)
            chargerGeohash(geohash)
            observedAt(observedAt)
            speed(speed)
            cost(basis, mills)
            if (basis != ChargeBasis.FREE && sessionFeeMills != null && sessionFeeMills > 0) cost(ChargeBasis.SESSION, sessionFeeMills)
            currency(CURRENCY)
            alt?.let { alt(it) }
            initializer()
        }
    }
}
