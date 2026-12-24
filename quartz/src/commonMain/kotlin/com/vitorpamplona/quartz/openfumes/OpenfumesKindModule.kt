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
package com.vitorpamplona.quartz.openfumes

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.openfumes` for `KindRegistry`:
 * `FuelPriceReportEvent` (1573), `FuelPointsAwardEvent` (1574), `FuelPledgeEvent` (1575),
 * `FuelPledgeClaimEvent` (1576), `FuelStationNameEvent` (1577), `FuelKeyMoveEvent` (1578),
 * `ChargingPriceReportEvent` (1579), `FuelStationPriceEvent` (31573).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object OpenfumesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(FuelPriceReportEvent.KIND, FuelPointsAwardEvent.KIND, FuelPledgeEvent.KIND, FuelPledgeClaimEvent.KIND, FuelStationNameEvent.KIND, FuelKeyMoveEvent.KIND, ChargingPriceReportEvent.KIND, FuelStationPriceEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            FuelPriceReportEvent.KIND -> {
                FuelPriceReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPointsAwardEvent.KIND -> {
                FuelPointsAwardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPledgeEvent.KIND -> {
                FuelPledgeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPledgeClaimEvent.KIND -> {
                FuelPledgeClaimEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelStationNameEvent.KIND -> {
                FuelStationNameEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelKeyMoveEvent.KIND -> {
                FuelKeyMoveEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChargingPriceReportEvent.KIND -> {
                ChargingPriceReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelStationPriceEvent.KIND -> {
                FuelStationPriceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 1577 -- an OpenFumes station name: the name is all there is, and it is a title.
                is FuelStationNameEvent -> {
                    tiers(event, event.name(), null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                FuelPriceReportEvent.KIND to KindName("Fuel Price Report", null),
                FuelPointsAwardEvent.KIND to KindName("Fuel Points Award", null),
                FuelPledgeEvent.KIND to KindName("Fuel Price Pledge", null),
                FuelPledgeClaimEvent.KIND to KindName("Fuel Pledge Claim", null),
                FuelStationNameEvent.KIND to KindName("Gas Station Name", null),
                FuelKeyMoveEvent.KIND to KindName("OpenFumes Key Move", null),
                ChargingPriceReportEvent.KIND to KindName("Charging Price Report", null),
                FuelStationPriceEvent.KIND to KindName("Gas Station Price", null),
            )
}
