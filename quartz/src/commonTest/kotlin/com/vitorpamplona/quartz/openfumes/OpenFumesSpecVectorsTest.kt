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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The examples of the OpenFumes v1 spec (github.com/ww4/openfumes, `docs/spec/openfumes-v1.md`,
 * read 2026-12-10, CC0), placeholders replaced with ids. The project's relay is not public yet, so
 * no events from it; the tag shapes match the builders in its `packages/protocol/src`.
 */
class OpenFumesSpecVectorsTest {
    private val reporter = "a".repeat(64)
    private val scorer = "b".repeat(64)
    private val pledger = "c".repeat(64)
    private val newKey = "d".repeat(64)
    private val reportId = "1".repeat(64)
    private val pledgeId = "2".repeat(64)

    private fun event(
        kind: Int,
        pubKey: String,
        vararg tags: Array<String>,
        content: String = "",
        createdAt: Long = 1796850000,
    ): Event = EventFactory.create("e".repeat(64), pubKey, createdAt, kind, arrayOf(*tags), content, "0".repeat(128))

    @Test
    fun fuelPriceReport() {
        val report =
            event(
                1573,
                reporter,
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dngy5k"),
                arrayOf("observed_at", "1796849700"),
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "diesel", "3.459", "cash"),
                arrayOf("price", "premium", "3.599"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "receipt", "regular"),
                arrayOf("evidence", "sign", "premium"),
                arrayOf("pump", "regular", "3.899"),
                arrayOf("client", "openfumes"),
                arrayOf("alt", "Fuel prices at Corner Fuel: regular \$2.899, diesel \$3.459 cash"),
            )
        assertIs<FuelPriceReportEvent>(report)
        assertEquals("osm:node/123456789", report.station())
        assertEquals("dngy5k", report.geohash())
        assertEquals(1796849700L, report.observedAt())
        assertEquals(3, report.prices().size)
        val (regular, diesel, premium) = report.prices()
        assertEquals(FuelGrade.REGULAR, regular.grade())
        assertEquals(2899L, regular.mills)
        assertEquals(PaymentType.CREDIT, regular.payment)
        assertEquals(PaymentType.CASH, diesel.payment)
        assertEquals("3.459", diesel.amount())
        assertEquals(PriceSource.RECEIPT, report.sourceOf("regular"))
        assertEquals(PriceSource.NONE, report.sourceOf("diesel"))
        assertEquals(PriceSource.SIGN, report.sourceOf(premium.fuel))
        assertEquals(3899L, report.pumpReadings().single().mills)
        assertEquals("USD", report.currency())
        assertEquals("gal", report.unit())
        assertTrue(report.isWellFormed())
    }

    @Test
    fun reportWithoutCurrencyIsNotWellFormed() {
        val report =
            event(
                1573,
                reporter,
                arrayOf("station", "osm:node/1"),
                arrayOf("g", "dngy5k"),
                arrayOf("observed_at", "1796850000"),
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "regular", "2.8999"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "none"),
            )
        assertIs<FuelPriceReportEvent>(report)
        // Four decimals is not a price: the line is dropped, not rounded.
        assertEquals(1, report.prices().size)
        assertFalse(report.isWellFormed())
    }

    @Test
    fun stationPrice() {
        val price =
            event(
                31573,
                scorer,
                arrayOf("d", "osm:node/123456789"),
                arrayOf("g", "dngy5k"),
                arrayOf("price", "regular", "2.899", "credit", "confirmed", "1796850000", reportId, "receipt"),
                arrayOf("price", "diesel", "3.459", "cash", "reported", "1796850000", reportId),
                arrayOf("pump", "regular", "3.899", "credit", "3.099", "1796850000", "1"),
                arrayOf("rules", "v1"),
            )
        assertIs<FuelStationPriceEvent>(price)
        assertEquals("osm:node/123456789", price.station())
        assertEquals("dngy5k", price.geohash())
        assertEquals(2, price.prices().size)
        val regular = price.priceOf("regular")!!
        assertTrue(regular.isConfirmed())
        assertEquals(PriceSource.RECEIPT, regular.source)
        assertEquals(reportId, regular.reportId)
        assertNull(price.priceOf("diesel"))
        val diesel = price.priceOf("diesel", PaymentType.CASH)!!
        assertEquals(PriceStatus.REPORTED, diesel.status)
        assertEquals(PriceSource.NONE, diesel.source)
        val warning = price.pumpWarnings().single()
        assertEquals("3.899", warning.shown())
        assertEquals("3.099", warning.charged())
        assertEquals(1, warning.reports)
        assertTrue(warning.isActive(1796850000 + 6 * 86400))
        assertTrue(price.activePumpWarnings(1796850000 + 8 * 86400).isEmpty())
        assertEquals("v1", price.rules())
        assertEquals(listOf(reportId, reportId), price.linkedEventIds())
        assertTrue(price.eventHints().isEmpty())
        assertEquals("31573:$scorer:osm:node/123456789", price.addressTag())
    }

    @Test
    fun pointsAward() {
        val award =
            event(
                1574,
                scorer,
                arrayOf("p", reporter),
                arrayOf("e", reportId, "wss://relay.example.com/"),
                arrayOf("station", "osm:node/123456789"),
                arrayOf("fuel", "regular"),
                arrayOf("points", "20"),
                arrayOf("reason", "price_change"),
                arrayOf("rules", "v1"),
            )
        assertIs<FuelPointsAwardEvent>(award)
        assertEquals(reporter, award.reporterKey())
        assertEquals(reportId, award.reportId())
        assertEquals("osm:node/123456789", award.station())
        assertEquals(FuelGrade.REGULAR, award.fuelGrade())
        assertEquals(20L, award.points())
        assertEquals(AwardReason.PRICE_CHANGE, award.reason())
        assertEquals(PaymentType.CREDIT, award.payment())
        assertFalse(award.isCharging())
        assertEquals(listOf(reporter), award.linkedPubKeys())
        assertEquals(listOf(reportId), award.linkedEventIds())
        assertEquals(NormalizedRelayUrl("wss://relay.example.com/"), award.eventHints().single().relay)
        assertTrue(award.pubKeyHints().isEmpty())
    }

    @Test
    fun chargingAward() {
        val award =
            event(
                1574,
                scorer,
                arrayOf("p", reporter),
                arrayOf("e", reportId),
                arrayOf("charger", "afdc:123456"),
                arrayOf("speed", "fast"),
                arrayOf("points", "10"),
                arrayOf("reason", "price_change"),
                arrayOf("rules", "v1"),
            )
        assertIs<FuelPointsAwardEvent>(award)
        assertTrue(award.isCharging())
        assertEquals("afdc:123456", award.charger())
        assertEquals(ChargerSpeed.FAST, award.chargerSpeed())
        assertNull(award.station())
        assertNull(award.fuel())
    }

    @Test
    fun pledge() {
        val pledge =
            event(
                1575,
                pledger,
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dngy5k"),
                arrayOf("fuel", "diesel"),
                arrayOf("amount", "500"),
                arrayOf("expires_at", "1797454800"),
                content = "Heading this way Friday",
            )
        assertIs<FuelPledgeEvent>(pledge)
        assertEquals("osm:node/123456789", pledge.station())
        assertEquals(FuelGrade.DIESEL, pledge.fuelGrade())
        assertEquals(500L, pledge.amount())
        assertEquals(1797454800L, pledge.expiresAt())
        assertFalse(pledge.isExpired(1797454799))
        assertTrue(pledge.isExpired(1797454800))
        assertEquals("Heading this way Friday", pledge.note())
        assertEquals("Heading this way Friday", pledge.indexableContent())
    }

    @Test
    fun claim() {
        val claim =
            event(
                1576,
                scorer,
                arrayOf("e", pledgeId, "", "pledge"),
                arrayOf("e", reportId, "", "report"),
                arrayOf("p", pledger, "", "pledger"),
                arrayOf("p", reporter, "wss://relay.example.com/", "reporter"),
                arrayOf("station", "osm:node/123456789"),
                arrayOf("amount", "500"),
                arrayOf("rules", "v1"),
            )
        assertIs<FuelPledgeClaimEvent>(claim)
        assertEquals(pledgeId, claim.pledgeId())
        assertEquals(reportId, claim.reportId())
        assertEquals(pledger, claim.pledgerKey())
        assertEquals(reporter, claim.reporterKey())
        assertEquals("pledge", claim.pledge()?.role)
        assertEquals(500L, claim.amount())
        assertEquals("osm:node/123456789", claim.station())
        assertEquals(listOf(pledgeId, reportId), claim.linkedEventIds())
        assertEquals(listOf(pledger, reporter), claim.linkedPubKeys())
        assertTrue(claim.eventHints().isEmpty())
        assertEquals(reporter, claim.pubKeyHints().single().pubkey)
        assertFalse(claim.isOverdue(1796850000 + 14 * 86400))
        assertTrue(claim.isOverdue(1796850000 + 14 * 86400 + 1))
    }

    @Test
    fun claimWithSwappedRolesKeepsThem() {
        val claim =
            event(
                1576,
                scorer,
                arrayOf("p", reporter, "", "reporter"),
                arrayOf("e", reportId, "", "report"),
                arrayOf("p", pledger, "", "pledger"),
                arrayOf("e", pledgeId, "", "pledge"),
            )
        assertIs<FuelPledgeClaimEvent>(claim)
        assertEquals(pledgeId, claim.pledgeId())
        assertEquals(pledger, claim.pledgerKey())
    }

    @Test
    fun stationName() {
        val name =
            event(
                1577,
                reporter,
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dngy5k"),
                arrayOf("name", "Corner Fuel"),
                arrayOf("evidence", "link", "https://example.com/corner-fuel"),
                arrayOf("client", "openfumes"),
                arrayOf("alt", "The gas station here is called Corner Fuel"),
            )
        assertIs<FuelStationNameEvent>(name)
        assertEquals("Corner Fuel", name.name())
        assertEquals(listOf("https://example.com/corner-fuel"), name.links())
        assertTrue(name.evidence().single().isLink())
        assertEquals("Corner Fuel", name.indexableContent())
        assertEquals("The gas station here is called Corner Fuel", name.alt())

        val plainLink =
            event(1577, reporter, arrayOf("name", "X"), arrayOf("evidence", "link", "http://example.com"))
        assertIs<FuelStationNameEvent>(plainLink)
        assertTrue(plainLink.evidence().isEmpty(), "only https links are evidence")
    }

    @Test
    fun keyMove() {
        val out = event(1578, reporter, arrayOf("p", newKey, "", "to"), arrayOf("alt", "Moving my OpenFumes account to another key"))
        val into = event(1578, newKey, arrayOf("p", reporter, "", "from"))
        assertIs<FuelKeyMoveEvent>(out)
        assertIs<FuelKeyMoveEvent>(into)
        assertEquals(newKey, out.newKey())
        assertNull(out.oldKey())
        assertEquals(reporter, into.oldKey())
        assertTrue(out.pairsWith(into))
        assertTrue(into.pairsWith(out))
        assertEquals(listOf(newKey), out.linkedPubKeys())

        val unmarked = event(1578, reporter, arrayOf("p", newKey))
        assertIs<FuelKeyMoveEvent>(unmarked)
        assertNull(unmarked.otherKey())
        assertTrue(unmarked.linkedPubKeys().isEmpty())
    }

    @Test
    fun chargingPrice() {
        val charge =
            event(
                1579,
                reporter,
                arrayOf("charger", "afdc:123456"),
                arrayOf("g", "dngy5k"),
                arrayOf("observed_at", "1796850000"),
                arrayOf("speed", "fast"),
                arrayOf("cost", "kwh", "0.480"),
                arrayOf("cost", "session", "1.000"),
                arrayOf("currency", "USD"),
                arrayOf("client", "openfumes"),
                arrayOf("alt", "Fast charging at City Garage: \$0.48 per kWh plus \$1.00 to start"),
            )
        assertIs<ChargingPriceReportEvent>(charge)
        assertEquals("afdc:123456", charge.charger())
        assertEquals(ChargerSpeed.FAST, charge.speed())
        assertEquals(ChargeBasis.KWH, charge.price()?.basis)
        assertEquals(480L, charge.price()?.mills)
        assertEquals("1.000", charge.sessionFee()?.amount())
        assertFalse(charge.isFree())

        val free = event(1579, reporter, arrayOf("charger", "afdc:1"), arrayOf("speed", "slow"), arrayOf("cost", "free"))
        assertIs<ChargingPriceReportEvent>(free)
        assertTrue(free.isFree())
        assertNull(free.sessionFee())
        assertEquals(free.createdAt, free.observedAt())
    }
}
