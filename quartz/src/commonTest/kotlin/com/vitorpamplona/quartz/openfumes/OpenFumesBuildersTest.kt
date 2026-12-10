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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PriceEvidenceTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.PumpReadingTag
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationName.tags.NameEvidenceTag
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.PumpWarningTag
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.StationPriceTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Every builder signs, reads back through EventFactory as its own class, and writes the spec's tags. */
class OpenFumesBuildersTest {
    private val reporter = NostrSignerInternal(KeyPair())
    private val scorer = NostrSignerInternal(KeyPair())
    private val pledger = NostrSignerInternal(KeyPair())
    private val relay = NormalizedRelayUrl("wss://relay.example.com/")
    private val station = "osm:node/123456789"
    private val t = 1796850000L

    private inline fun <reified T : Event> roundTrip(event: Event): T = assertIs<T>(Event.fromJson(event.toJson()))

    private fun Event.tagsNamed(name: String) = tags.filter { it[0] == name }

    private suspend fun report() =
        reporter.sign(
            FuelPriceReportEvent.build(
                station = station,
                geohash = "dngy5k",
                prices =
                    listOf(
                        ReportedPriceTag("regular", 2899),
                        ReportedPriceTag("diesel", 3459, PaymentType.CASH),
                    ),
                observedAt = t - 300,
                evidence = listOf(PriceEvidenceTag("receipt", listOf("regular"))),
                pumpReadings = listOf(PumpReadingTag("regular", 3899)),
                alt = "Fuel prices at Corner Fuel",
                createdAt = t,
            ),
        )

    @Test
    fun priceReport() =
        runTest {
            val read = roundTrip<FuelPriceReportEvent>(report())
            assertContentEquals(arrayOf("price", "regular", "2.899"), read.tagsNamed("price")[0])
            assertContentEquals(arrayOf("price", "diesel", "3.459", "cash"), read.tagsNamed("price")[1])
            assertContentEquals(arrayOf("g", "dngy5k"), read.tagsNamed("g").single())
            assertContentEquals(arrayOf("evidence", "receipt", "regular"), read.tagsNamed("evidence").single())
            assertContentEquals(arrayOf("pump", "regular", "3.899"), read.tagsNamed("pump").single())
            assertTrue(read.isWellFormed())
            assertEquals(t - 300, read.observedAt())
            assertEquals(PriceSource.RECEIPT, read.sourceOf("regular"))
        }

    @Test
    fun typedReportSaysSo() =
        runTest {
            val typed =
                reporter.sign(FuelPriceReportEvent.build(station, "dngy5k", listOf(ReportedPriceTag("e85", 2450)), observedAt = t, createdAt = t))
            assertContentEquals(arrayOf("evidence", "none"), roundTrip<FuelPriceReportEvent>(typed).tagsNamed("evidence").single())
        }

    @Test
    fun stationPrice() =
        runTest {
            val report = report()
            val price =
                scorer.sign(
                    FuelStationPriceEvent.build(
                        station = station,
                        geohash = "dngy5k",
                        prices =
                            listOf(
                                StationPriceTag("regular", 2899, PaymentType.CREDIT, PriceStatus.CONFIRMED, t - 300, report.id, PriceSource.RECEIPT),
                                StationPriceTag("diesel", 3459, PaymentType.CASH, PriceStatus.REPORTED, t - 300, report.id),
                            ),
                        pumpWarnings = listOf(PumpWarningTag("regular", 3899, PaymentType.CREDIT, 2899, t - 300, 1)),
                        createdAt = t,
                    ),
                )
            val read = roundTrip<FuelStationPriceEvent>(price)
            assertEquals(station, read.dTag())
            assertContentEquals(
                arrayOf("price", "regular", "2.899", "credit", "confirmed", "${t - 300}", report.id, "receipt"),
                read.tagsNamed("price")[0],
            )
            assertContentEquals(arrayOf("price", "diesel", "3.459", "cash", "reported", "${t - 300}", report.id), read.tagsNamed("price")[1])
            assertContentEquals(arrayOf("pump", "regular", "3.899", "credit", "2.899", "${t - 300}", "1"), read.tagsNamed("pump").single())
            assertContentEquals(arrayOf("rules", "v1"), read.tagsNamed("rules").single())
            assertEquals(read.prices(), price.prices())
        }

    @Test
    fun pointsAward() =
        runTest {
            val report = report()
            val award =
                scorer.sign(
                    FuelPointsAwardEvent.build(
                        reporter = PTag(report.pubKey),
                        report = EventHintBundle<Event>(report, relay),
                        points = 30,
                        reason = AwardReason.PRICE_CHANGE,
                        station = station,
                        fuel = "diesel",
                        payment = PaymentType.CASH,
                    ),
                )
            val read = roundTrip<FuelPointsAwardEvent>(award)
            assertEquals(report.createdAt, read.createdAt, "an award is dated like its report")
            assertEquals(report.pubKey, read.reporterKey())
            assertEquals(report.id, read.reportId())
            assertEquals(relay, read.eventHints().single().relay)
            assertEquals(30L, read.points())
            assertEquals(PaymentType.CASH, read.payment())
            assertContentEquals(arrayOf("payment", "cash"), read.tagsNamed("payment").single())

            val credit = scorer.sign(FuelPointsAwardEvent.build(PTag(report.pubKey), report.id, 3, AwardReason.CONFIRMATION, t, station, "regular"))
            assertTrue(roundTrip<FuelPointsAwardEvent>(credit).tagsNamed("payment").isEmpty())
        }

    @Test
    fun pledgeAndClaim() =
        runTest {
            val report = report()
            val pledge =
                pledger.sign(
                    FuelPledgeEvent.build(station, "dngy5k", sats = 500, expiresAt = t + 7 * 86400, fuel = "diesel", note = "Heading this way Friday", createdAt = t - 3600),
                )
            val readPledge = roundTrip<FuelPledgeEvent>(pledge)
            assertEquals(500L, readPledge.amount())
            assertEquals("diesel", readPledge.fuel())
            assertEquals("Heading this way Friday", readPledge.note())

            val claim = scorer.sign(FuelPledgeClaimEvent.build(EventHintBundle(pledge), EventHintBundle(report, relay)))
            val read = roundTrip<FuelPledgeClaimEvent>(claim)
            assertEquals(report.createdAt, read.createdAt, "a claim is dated like the winning report")
            assertContentEquals(arrayOf("e", pledge.id, "", "pledge"), read.tagsNamed("e")[0])
            assertContentEquals(arrayOf("e", report.id, relay.url, "report"), read.tagsNamed("e")[1])
            assertContentEquals(arrayOf("p", pledge.pubKey, "", "pledger"), read.tagsNamed("p")[0])
            assertContentEquals(arrayOf("p", report.pubKey, "", "reporter"), read.tagsNamed("p")[1])
            assertEquals(500L, read.amount())
            assertEquals(station, read.station())
            assertEquals(report.id, read.eventHints().single().eventId)
        }

    @Test
    fun stationName() =
        runTest {
            val name =
                reporter.sign(
                    FuelStationNameEvent.build(station, "dngy5k", "Corner Fuel", NameEvidenceTag.assembleLink("https://example.com/x").let(NameEvidenceTag::parse)!!),
                )
            val read = roundTrip<FuelStationNameEvent>(name)
            assertEquals("Corner Fuel", read.name())
            assertEquals(listOf("https://example.com/x"), read.links())
            val fields = assertIs<IndexableFields.Tiered>(SearchFieldExtractor.extract(read))
            assertEquals(listOf("Corner Fuel"), fields.primary)
        }

    @Test
    fun keyMove() =
        runTest {
            val newKey = NostrSignerInternal(KeyPair())
            val out = roundTrip<FuelKeyMoveEvent>(reporter.sign(FuelKeyMoveEvent.buildMoveTo(PTag(newKey.pubKey))))
            val into = roundTrip<FuelKeyMoveEvent>(newKey.sign(FuelKeyMoveEvent.buildMoveFrom(PTag(reporter.pubKey))))
            assertContentEquals(arrayOf("p", newKey.pubKey, "", "to"), out.tagsNamed("p").single())
            assertContentEquals(arrayOf("p", reporter.pubKey, "", "from"), into.tagsNamed("p").single())
            assertTrue(out.pairsWith(into))
        }

    @Test
    fun chargingPrice() =
        runTest {
            val charge =
                reporter.sign(
                    ChargingPriceReportEvent.build("afdc:123456", "dngy5k", ChargerSpeed.FAST, ChargeBasis.KWH, 480, observedAt = t - 60, sessionFeeMills = 1000),
                )
            val read = roundTrip<ChargingPriceReportEvent>(charge)
            assertContentEquals(arrayOf("cost", "kwh", "0.480"), read.tagsNamed("cost")[0])
            assertContentEquals(arrayOf("cost", "session", "1.000"), read.tagsNamed("cost")[1])
            assertEquals(ChargerSpeed.FAST, read.speed())

            val free = reporter.sign(ChargingPriceReportEvent.build("afdc:1", "dngy5k", ChargerSpeed.SLOW, ChargeBasis.FREE, null, t, sessionFeeMills = 500))
            assertContentEquals(arrayOf("cost", "free"), roundTrip<ChargingPriceReportEvent>(free).tagsNamed("cost").single())
        }
}
