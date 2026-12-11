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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.pledge.tags.ExpiresAtTag
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.points.tags.PointsTag
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.priceReport.PumpMismatch
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PriceEvidenceTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationName.tags.NameEvidenceTag
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.PumpWarningTag
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.StationPriceTag
import com.vitorpamplona.quartz.openfumes.tags.ObservedAtTag
import com.vitorpamplona.quartz.openfumes.tags.SatsAmountTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Regression tests for the review of the OpenFumes kinds: hostile input reads as null, builders refuse what no reader takes back. */
class OpenFumesAuditTest {
    private val reporter = "a".repeat(64)
    private val scorer = "b".repeat(64)
    private val reportId = "1".repeat(64)
    private val pledgeId = "2".repeat(64)
    private val day = 86_400L
    private val t = 1796850000L

    private fun event(
        kind: Int,
        pubKey: String,
        vararg tags: Array<String>,
        content: String = "",
    ): Event = EventFactory.create("e".repeat(64), pubKey, t, kind, arrayOf(*tags), content, "0".repeat(128))

    private fun report(vararg extra: Array<String>): FuelPriceReportEvent {
        val base =
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dngy5k"),
                arrayOf("observed_at", "1796849700"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
            )
        return assertIs(event(1573, reporter, *base, *extra))
    }

    // 1. Amount overflow

    @Test
    fun amountsPastNineWholeDigitsAreRefused() {
        assertNull(UsdAmount.parseMills("18446744073709552"), "used to wrap to 384 mills")
        assertNull(UsdAmount.parseMills("10000000000000000"), "used to read negative")
        assertNull(UsdAmount.parseMills("1000000000"))
        assertNull(UsdAmount.parseMills("1000000000.5"))
        assertNull(UsdAmount.parseMills(".48"), "the reference wants a whole digit")
        assertEquals(UsdAmount.MAX_MILLS, UsdAmount.parseMills("999999999.999"))
        assertEquals(1_000L, UsdAmount.parseMills("000000001"))

        val hostile = report(arrayOf("price", "regular", "18446744073709552"), arrayOf("evidence", "none"))
        assertTrue(hostile.prices().isEmpty())
        assertFalse(hostile.isWellFormed())

        val price =
            event(31573, scorer, arrayOf("d", "osm:node/1"), arrayOf("price", "regular", "10000000000000000", "credit", "reported", "$t", reportId))
        assertIs<FuelStationPriceEvent>(price)
        assertTrue(price.prices().isEmpty())
    }

    @Test
    fun formatNeverThrowsButWritersRefuseBadAmounts() {
        assertEquals("-0.001", UsdAmount.format(-1))
        assertEquals("-2.500", UsdAmount.format(-2500))
        assertEquals("-9223372036854775.808", UsdAmount.format(Long.MIN_VALUE))
        assertEquals("-0.005", ReportedPriceTag("regular", -5).amount())
        assertFailsWith<IllegalArgumentException> { UsdAmount.encode(-1) }
        assertFailsWith<IllegalArgumentException> { UsdAmount.encode(UsdAmount.MAX_MILLS + 1) }
        assertFailsWith<IllegalArgumentException> { ReportedPriceTag.assemble("regular", -5) }
        assertEquals("999999999.999", UsdAmount.encode(UsdAmount.MAX_MILLS))
    }

    // 2. Freshness boundaries

    @Test
    fun freshnessEndsAtTheLimitNotAfterIt() {
        val now = 2_000_000_000L
        assertEquals(PriceFreshness.FRESH, PriceFreshness.ofFuel(now - day + 1, now))
        assertEquals(PriceFreshness.AGING, PriceFreshness.ofFuel(now - day, now))
        assertEquals(PriceFreshness.AGING, PriceFreshness.ofFuel(now - 3 * day + 1, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofFuel(now - 3 * day, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofFuel(now - 14 * day + 1, now))
        assertEquals(PriceFreshness.EXPIRED, PriceFreshness.ofFuel(now - 14 * day, now))

        assertEquals(PriceFreshness.FRESH, PriceFreshness.ofCharging(now - 7 * day + 1, now))
        assertEquals(PriceFreshness.AGING, PriceFreshness.ofCharging(now - 7 * day, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofCharging(now - 30 * day, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofCharging(now - 90 * day + 1, now))
        assertEquals(PriceFreshness.EXPIRED, PriceFreshness.ofCharging(now - 90 * day, now))
    }

    // 3. Charging builders and readers

    @Test
    fun chargingBuildersRefuseInvalidCombinations() {
        assertFailsWith<IllegalArgumentException> {
            ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.FAST, ChargeBasis.FREE, 480, t)
        }
        assertFailsWith<IllegalArgumentException> {
            ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.FAST, ChargeBasis.SESSION, 1000, t)
        }
        assertFailsWith<IllegalArgumentException> {
            ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.FAST, ChargeBasis.KWH, 0, t)
        }
        assertFailsWith<IllegalArgumentException> {
            ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.FAST, ChargeBasis.KWH, 480, t, sessionFeeMills = -1)
        }
        assertFailsWith<IllegalArgumentException> { ChargeCostTag.assemble(ChargeBasis.FREE, 0) }

        val free = ChargingPriceReportEvent.buildFree("afdc:1", "dngy5k", ChargerSpeed.SLOW, t, createdAt = t)
        assertContentEquals(arrayOf("cost", "free"), free.tags.single { it[0] == "cost" })

        val noFee = ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.FAST, ChargeBasis.MINUTE, 50, t, createdAt = t)
        assertEquals(1, noFee.tags.count { it[0] == "cost" }, "a zero fee writes no tag")
    }

    @Test
    fun chargingCostsReadOnlyWhenWellFormed() {
        fun charge(vararg costs: Array<String>): ChargingPriceReportEvent = assertIs(event(1579, reporter, arrayOf("charger", "afdc:1"), arrayOf("speed", "fast"), *costs, arrayOf("currency", "USD")))

        val sessionOnly = charge(arrayOf("cost", "session", "1.000"))
        assertNull(sessionOnly.price())
        assertNull(sessionOnly.sessionFee())
        assertFalse(sessionOnly.isFree())

        assertNull(charge(arrayOf("cost", "free"), arrayOf("cost", "session", "1.000")).price(), "free with a fee")
        assertNull(charge(arrayOf("cost", "kwh", "0.480"), arrayOf("cost", "hour", "2.000")).price(), "two prices")
        assertNull(charge(arrayOf("cost", "kwh", "0.480"), arrayOf("cost", "session", "1"), arrayOf("cost", "session", "2")).price(), "two fees")
        assertNull(charge(arrayOf("cost", "kwh", "0.480"), arrayOf("cost", "month", "9")).price(), "an unknown cost")
        assertNull(charge(arrayOf("cost", "kwh", "0")).price(), "a zero price")

        val ok = charge(arrayOf("cost", "kwh", "0.480"), arrayOf("cost", "session", "1.000"))
        assertEquals(480L, ok.price()?.mills)
        assertEquals(1000L, ok.sessionFee()?.mills)
        assertTrue(charge(arrayOf("cost", "free")).isFree())
    }

    // 4. Tag order, so a republished award or claim has the scorer's id

    @Test
    fun awardsAndClaimsHaveTheScorersTagOrderAndId() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val cash = FuelPointsAwardEvent.build(PTag(reporter), reportId, 10, AwardReason.PRICE_CHANGE, t, "osm:node/1", "diesel", payment = PaymentType.CASH)
            assertEquals(listOf("p", "e", "station", "fuel", "payment", "points", "reason", "rules"), cash.tags.map { it[0] })

            val reference =
                EventTemplate<Event>(
                    t,
                    FuelPointsAwardEvent.KIND,
                    arrayOf(
                        arrayOf("p", reporter),
                        arrayOf("e", reportId),
                        arrayOf("station", "osm:node/1"),
                        arrayOf("fuel", "diesel"),
                        arrayOf("payment", "cash"),
                        arrayOf("points", "10"),
                        arrayOf("reason", "price_change"),
                        arrayOf("rules", "v1"),
                    ),
                    "",
                )
            assertEquals(signer.sign(reference).id, signer.sign(cash).id)

            val charging = FuelPointsAwardEvent.build(PTag(reporter), reportId, 3, AwardReason.CONFIRMATION, t, charger = "afdc:1", speed = ChargerSpeed.FAST)
            assertEquals(listOf("p", "e", "charger", "speed", "points", "reason", "rules"), charging.tags.map { it[0] })

            val name = FuelPointsAwardEvent.build(PTag(reporter), reportId, 15, AwardReason.STATION_NAME, t, "osm:node/1")
            assertEquals(listOf("p", "e", "station", "points", "reason", "rules"), name.tags.map { it[0] })

            assertFailsWith<IllegalArgumentException> {
                FuelPointsAwardEvent.build(PTag(reporter), reportId, 3, AwardReason.CONFIRMATION, t, "osm:node/1", "diesel", charger = "afdc:1", speed = ChargerSpeed.FAST)
            }
            assertFailsWith<IllegalArgumentException> {
                FuelPointsAwardEvent.build(PTag(reporter), reportId, 3, AwardReason.CONFIRMATION, t, "osm:node/1")
            }

            val claim = FuelPledgeClaimEvent.build(pledgeId, reportId, scorer, reporter, 500, t, "osm:node/1")
            val referenceClaim =
                EventTemplate<Event>(
                    t,
                    FuelPledgeClaimEvent.KIND,
                    arrayOf(
                        arrayOf("e", pledgeId, "", "pledge"),
                        arrayOf("e", reportId, "", "report"),
                        arrayOf("p", scorer, "", "pledger"),
                        arrayOf("p", reporter, "", "reporter"),
                        arrayOf("station", "osm:node/1"),
                        arrayOf("amount", "500"),
                        arrayOf("rules", "v1"),
                    ),
                    "",
                )
            assertEquals(signer.sign(referenceClaim).id, signer.sign(claim).id)
        }

    // 5. Name evidence links

    @Test
    fun nameEvidenceLinksHideNoHost() {
        assertEquals("example.com", NameEvidenceTag.linkHost("https://example.com/corner-fuel"))
        assertEquals("maps.example.org", NameEvidenceTag.linkHost("https://maps.example.org:8443/place?id=1"))
        assertNull(NameEvidenceTag.linkHost("https://bank.com@evil.example/"), "user info")
        assertNull(NameEvidenceTag.linkHost("https://user:pw@example.com/"), "user info")
        assertNull(NameEvidenceTag.linkHost("https://localhost/x"), "no dot")
        assertNull(NameEvidenceTag.linkHost("https://example.com/" + "a".repeat(500)), "too long")
        assertNull(NameEvidenceTag.linkHost("http://example.com/"))
        assertNull(NameEvidenceTag.linkHost("https://exa mple.com/"))
        assertNull(NameEvidenceTag.linkHost("https:///x"))

        assertNull(NameEvidenceTag.parse(arrayOf("evidence", "link", "https://bank.com@evil.example/")))
        assertNull(NameEvidenceTag.parse(arrayOf("evidence", "rumor")), "only sign, receipt and link")
        assertEquals("example.com", NameEvidenceTag.parse(arrayOf("evidence", "link", "https://example.com/x"))?.host())
        assertNull(NameEvidenceTag.parse(arrayOf("evidence", "sign"))?.host())
        assertFailsWith<IllegalArgumentException> { NameEvidenceTag.assembleLink("https://bank.com@evil.example/") }

        val name =
            event(1577, reporter, arrayOf("station", "osm:node/1"), arrayOf("name", "Corner Fuel"), arrayOf("evidence", "link", "https://a@b.example/"))
        assertIs<FuelStationNameEvent>(name)
        assertTrue(name.links().isEmpty())
    }

    // 6. isWellFormed matches the reference parser

    @Test
    fun wellFormedReportsMatchTheReference() {
        val ok = arrayOf(arrayOf("price", "regular", "2.899"), arrayOf("price", "regular", "2.799", "cash"), arrayOf("evidence", "none"))
        assertTrue(report(*ok).isWellFormed(), "a cash and a credit price of one fuel")
        assertTrue(
            report(
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "premium", "3.599"),
                arrayOf("evidence", "receipt", "regular"),
                arrayOf("evidence", "sign", "premium"),
                arrayOf("pump", "regular", "3.899"),
            ).isWellFormed(),
        )

        fun bad(
            why: String,
            vararg tags: Array<String>,
        ) = assertFalse(report(*tags).isWellFormed(), why)

        bad("no price", arrayOf("evidence", "none"))
        bad("no evidence", arrayOf("price", "regular", "2.899"))
        bad("unknown fuel", arrayOf("price", "kerosene", "2.899"), arrayOf("evidence", "none"))
        bad("two prices for one fuel and payment", arrayOf("price", "regular", "2.899"), arrayOf("price", "regular", "2.799"), arrayOf("evidence", "none"))
        bad("unknown payment", arrayOf("price", "regular", "2.899", "card"), arrayOf("evidence", "none"))
        bad("an unreadable price beside a good one", arrayOf("price", "regular", "2.899"), arrayOf("price", "diesel", "x"), arrayOf("evidence", "none"))
        bad("unknown evidence", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "hearsay", "regular"))
        bad("reserved evidence", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "station", "regular"))
        bad("evidence without a fuel", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "receipt"))
        bad("evidence for an unknown fuel", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "receipt", "kerosene"))
        bad("evidence for a fuel without a price", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "receipt", "diesel"))
        bad(
            "two kinds of evidence for one fuel",
            arrayOf("price", "regular", "2.899"),
            arrayOf("evidence", "receipt", "regular"),
            arrayOf("evidence", "photo", "regular"),
        )
        bad("none beside other evidence", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "none"), arrayOf("evidence", "sign", "regular"))
        bad("pump without a receipt", arrayOf("price", "regular", "2.899"), arrayOf("evidence", "photo", "regular"), arrayOf("pump", "regular", "2.899"))
        bad(
            "two pump readings for one fuel",
            arrayOf("price", "regular", "2.899"),
            arrayOf("evidence", "receipt", "regular"),
            arrayOf("pump", "regular", "2.899"),
            arrayOf("pump", "regular", "2.999"),
        )
        bad("two currencies", *ok, arrayOf("currency", "USD"))

        fun withBase(
            station: String,
            geohash: String,
        ): FuelPriceReportEvent =
            assertIs(
                event(
                    1573,
                    reporter,
                    arrayOf("station", station),
                    arrayOf("g", geohash),
                    arrayOf("observed_at", "1796849700"),
                    arrayOf("currency", "USD"),
                    arrayOf("unit", "gal"),
                    *ok,
                ),
            )
        assertFalse(withBase("osm:node/0123", "dngy5k").isWellFormed(), "leading zero")
        assertFalse(withBase("osm:area/1", "dngy5k").isWellFormed())
        assertFalse(withBase("osm:node/1", "dngy5").isWellFormed(), "five characters")
        assertFalse(withBase("osm:node/1", "dngy5a").isWellFormed(), "not the geohash alphabet")
        assertTrue(withBase("osm:way/1", "9q8yyk").isWellFormed())
    }

    // 7. A key cannot move to itself

    @Test
    fun keyMoveNeedsOnePTagNamingAnotherKey() {
        val self = event(1578, reporter, arrayOf("p", reporter, "", "to"))
        assertIs<FuelKeyMoveEvent>(self)
        assertNull(self.newKey())
        assertNull(self.otherKey())
        assertTrue(self.linkedPubKeys().isEmpty())

        val selfFrom = event(1578, reporter, arrayOf("p", reporter, "", "from"))
        assertIs<FuelKeyMoveEvent>(selfFrom)
        assertNull(selfFrom.oldKey())

        val twoKeys = event(1578, reporter, arrayOf("p", scorer, "", "to"), arrayOf("p", "c".repeat(64)))
        assertIs<FuelKeyMoveEvent>(twoKeys)
        assertNull(twoKeys.newKey(), "exactly one p tag")
        assertTrue(twoKeys.linkedPubKeys().isEmpty())

        val notHex = event(1578, reporter, arrayOf("p", "z".repeat(64), "", "to"))
        assertIs<FuelKeyMoveEvent>(notHex)
        assertNull(notHex.newKey())
    }

    // 8. Lax parsers

    @Test
    fun wholeNumbersAreStrict() {
        for (bad in listOf("-5", "+5", "05", "", " 5", "5 ", "1e3", "1".repeat(16))) {
            assertNull(PointsTag.parse(arrayOf("points", bad)), "points $bad")
            assertNull(ObservedAtTag.parse(arrayOf("observed_at", bad)), "observed_at $bad")
            assertNull(ExpiresAtTag.parse(arrayOf("expires_at", bad)), "expires_at $bad")
            assertNull(SatsAmountTag.parse(arrayOf("amount", bad)), "amount $bad")
        }
        assertEquals(0L, PointsTag.parse(arrayOf("points", "0")))
        assertEquals(20L, PointsTag.parse(arrayOf("points", "20")))
        assertNull(SatsAmountTag.parse(arrayOf("amount", "0")), "a pledge pays at least one sat")
        assertEquals(1L, SatsAmountTag.parse(arrayOf("amount", "1")))
        assertNull(PumpWarningTag.parse(arrayOf("pump", "regular", "3.899", "credit", "3.099", "-1", "1")))
        assertNull(PumpWarningTag.parse(arrayOf("pump", "regular", "3.899", "credit", "3.099", "$t", "-1")))
        assertNull(PumpWarningTag.parse(arrayOf("pump", "regular", "3.899", "credit", "3.099", "$t", "99999999999")))
        assertNull(StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "+$t", reportId)))
    }

    @Test
    fun unknownSlotsAreInvalidNotDefaults() {
        assertNull(ReportedPriceTag.parse(arrayOf("price", "regular", "2.899", "credit")))
        assertNull(ReportedPriceTag.parse(arrayOf("price", "regular", "2.899", "card")))
        assertNull(ReportedPriceTag.parse(arrayOf("price", "regular", "2.899", "")))
        assertEquals(PaymentType.CASH, ReportedPriceTag.parse(arrayOf("price", "regular", "2.899", "cash"))?.payment)

        val award =
            event(1574, scorer, arrayOf("p", reporter), arrayOf("e", reportId), arrayOf("station", "osm:node/1"), arrayOf("fuel", "regular"), arrayOf("payment", "card"))
        assertIs<FuelPointsAwardEvent>(award)
        assertNull(award.payment())
        val credit = event(1574, scorer, arrayOf("p", reporter), arrayOf("e", reportId))
        assertIs<FuelPointsAwardEvent>(credit)
        assertEquals(PaymentType.CREDIT, credit.payment())

        assertFalse(OsmStationId.isValid("osm:node/0123"))
        assertFalse(OsmStationId.isValid("osm:node/0"))
        assertTrue(OsmStationId.isValid("osm:node/10"))

        for (zero in listOf("0", "0.000", "0.0")) {
            for (basis in listOf("kwh", "minute", "hour", "session")) {
                assertNull(ChargeCostTag.parse(arrayOf("cost", basis, zero)), "$basis $zero")
            }
        }

        assertNull(StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "$t", reportId, "station")))
        assertNull(StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "$t", reportId, "none")))
        assertNull(StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "$t")), "no report id")
        assertNull(StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "$t", "")))
        assertEquals(PriceSource.PHOTO, StationPriceTag.parse(arrayOf("price", "regular", "2.899", "credit", "reported", "$t", reportId, "photo"))?.source)
    }

    // 9. Builders that wrote unreadable tags

    @Test
    fun buildersRefuseTagsNoReaderTakesBack() =
        runTest {
            assertFailsWith<IllegalArgumentException> { SatsAmountTag.assemble(0) }
            assertFailsWith<IllegalArgumentException> { FuelPledgeEvent.build("osm:node/1", "dngy5k", 0, t + day) }
            assertFailsWith<IllegalArgumentException> { FuelPledgeClaimEvent.build(pledgeId, reportId, scorer, reporter, 0, t) }
            assertFailsWith<IllegalArgumentException> { PointsTag.assemble(-1) }
            assertFailsWith<IllegalArgumentException> { ObservedAtTag.assemble(-1) }

            val pledger = NostrSignerInternal(KeyPair())
            val noAmount =
                pledger.sign(
                    EventTemplate<FuelPledgeEvent>(t, FuelPledgeEvent.KIND, arrayOf(arrayOf("station", "osm:node/1"), arrayOf("g", "dngy5k")), ""),
                )
            val aReport = NostrSignerInternal(KeyPair()).sign(FuelPriceReportEvent.build("osm:node/1", "dngy5k", listOf(ReportedPriceTag("regular", 2899)), t, createdAt = t))
            assertFailsWith<IllegalArgumentException> {
                FuelPledgeClaimEvent.build(EventHintBundle(noAmount), EventHintBundle(aReport))
            }

            val noId = StationPriceTag("regular", 2899, PaymentType.CREDIT, PriceStatus.REPORTED, t, "")
            assertFailsWith<IllegalArgumentException> { noId.toTagArray() }
            val stationSource = StationPriceTag("regular", 2899, PaymentType.CREDIT, PriceStatus.REPORTED, t, reportId, PriceSource.STATION)
            assertFailsWith<IllegalArgumentException> { stationSource.toTagArray() }
            assertFailsWith<IllegalArgumentException> { PriceEvidenceTag.assemble("receipt", emptyList()) }
            assertFailsWith<IllegalArgumentException> { PriceEvidenceTag.assemble("hearsay", listOf("regular")) }
            assertFailsWith<IllegalArgumentException> { FuelPriceReportEvent.build("osm:node/1", "dngy5k", emptyList(), t) }
        }

    // 10. Pump mismatches

    @Test
    fun pumpMismatchesFollowTheReceipt() {
        assertEquals(11L, UsdAmount.PUMP_MATCH_TOLERANCE_MILLS)
        assertTrue(UsdAmount.matches(2890, 2899))
        assertTrue(UsdAmount.matches(2899, 2910))
        assertFalse(UsdAmount.matches(2899, 2911))

        val mismatch =
            report(arrayOf("price", "regular", "2.899"), arrayOf("evidence", "receipt", "regular"), arrayOf("pump", "regular", "3.899"))
        assertEquals(listOf(PumpMismatch("regular", 3899, 2899)), mismatch.pumpMismatches())

        val withinTolerance =
            report(arrayOf("price", "regular", "2.899"), arrayOf("evidence", "receipt", "regular"), arrayOf("pump", "regular", "2.89"))
        assertSame(emptyList(), withinTolerance.pumpMismatches())

        val photo =
            report(arrayOf("price", "regular", "2.899"), arrayOf("evidence", "photo", "regular"), arrayOf("pump", "regular", "3.899"))
        assertTrue(photo.pumpMismatches().isEmpty(), "only a receipt says what was charged")

        val cashFirst =
            report(
                arrayOf("price", "regular", "2.799", "cash"),
                arrayOf("price", "regular", "2.899"),
                arrayOf("evidence", "receipt", "regular"),
                arrayOf("pump", "regular", "3.000"),
            )
        assertEquals(listOf(PumpMismatch("regular", 3000, 2899)), cashFirst.pumpMismatches(), "compared to the credit price")

        val matchesCash =
            report(
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "regular", "2.799", "cash"),
                arrayOf("evidence", "receipt", "regular"),
                arrayOf("pump", "regular", "2.799"),
            )
        assertTrue(matchesCash.pumpMismatches().isEmpty())

        val noPrice = report(arrayOf("evidence", "receipt", "diesel"), arrayOf("pump", "diesel", "3.000"))
        assertTrue(noPrice.pumpMismatches().isEmpty())
    }

    // 11. Allocation-free readers

    @Test
    fun readersFindOneTagAndAllocateNothingWhenEmpty() {
        val claim = event(1576, scorer, arrayOf("rules", "v1"))
        assertIs<FuelPledgeClaimEvent>(claim)
        assertSame(emptyList(), claim.linkedEventIds())
        assertSame(emptyList(), claim.linkedPubKeys())

        val full =
            event(1576, scorer, arrayOf("e", pledgeId, "", "pledge"), arrayOf("e", reportId, "", "report"), arrayOf("p", reporter, "", "reporter"))
        assertIs<FuelPledgeClaimEvent>(full)
        assertEquals(listOf(pledgeId, reportId), full.linkedEventIds())
        assertEquals(listOf(reporter), full.linkedPubKeys())

        assertEquals(listOf("regular", "premium"), PriceEvidenceTag.parse(arrayOf("evidence", "photo", "regular", "", "premium"))?.fuels)

        val station =
            event(
                31573,
                scorer,
                arrayOf("d", "osm:node/1"),
                arrayOf("price", "regular", "2.899", "credit", "reported", "$t", reportId),
                arrayOf("price", "regular", "2.799", "cash", "confirmed", "$t", reportId),
                arrayOf("pump", "regular", "3.899", "credit", "2.899", "${t - 8 * day}", "1"),
                arrayOf("pump", "diesel", "3.899", "credit", "2.899", "$t", "2"),
            )
        assertIs<FuelStationPriceEvent>(station)
        assertEquals(2799L, station.priceOf("regular", PaymentType.CASH)?.mills)
        assertEquals(2899L, station.priceOf("regular")?.mills)
        assertNull(station.priceOf("diesel"))
        assertEquals(listOf("diesel"), station.activePumpWarnings(t).map { it.fuel })
        assertSame(emptyList(), station.activePumpWarnings(t + 30 * day))
    }

    // 12. Station names and the pledge note

    @Test
    fun stationNamesFollowTheSpec() {
        fun named(name: String): FuelStationNameEvent = assertIs(event(1577, reporter, arrayOf("station", "osm:node/1"), arrayOf("name", name), arrayOf("evidence", "sign")))

        assertEquals("Corner Fuel", named("Corner Fuel").name())
        assertEquals("x".repeat(60), named("x".repeat(60)).name())
        assertNull(named("x".repeat(61)).name(), "longer than 60")
        assertEquals(62, named("😀".repeat(31)).name()?.length, "31 characters in 62 UTF-16 units: counted in characters")
        assertNull(named("😀".repeat(61)).name())
        assertNull(named("www.cornerfuel.com").name(), "a web address")
        assertNull(named("Corner https://x.example").name(), "a web address")
        assertNull(named("Corner\nFuel").name(), "a control character")
        assertNull(named(" Corner").name())
        assertNull(named("   ").name())
        assertEquals("", named("x".repeat(61)).indexableContent())

        assertFailsWith<IllegalArgumentException> {
            FuelStationNameEvent.build("osm:node/1", "dngy5k", "x".repeat(61), NameEvidenceTag(NameEvidenceTag.SIGN))
        }
    }

    @Test
    fun pledgeNoteCitesNostrEntities() {
        val cited = "f".repeat(64)
        val pledge = event(1575, reporter, arrayOf("station", "osm:node/1"), arrayOf("amount", "500"), content = "Ask ${NPub.createNostrUri(cited)} for directions")
        assertIs<FuelPledgeEvent>(pledge)
        assertEquals(listOf(cited), pledge.linkedPubKeys())
        assertSame(emptyList(), pledge.linkedEventIds())

        val plain = event(1575, reporter, arrayOf("station", "osm:node/1"), content = "Heading this way Friday")
        assertIs<FuelPledgeEvent>(plain)
        assertTrue(plain.linkedPubKeys().isEmpty())
    }
}
