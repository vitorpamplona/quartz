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
package com.vitorpamplona.quartz.openfumes.claim

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.openfumes.claim.tags.ClaimEventTag
import com.vitorpamplona.quartz.openfumes.claim.tags.ClaimPartyTag
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.tags.rules
import com.vitorpamplona.quartz.openfumes.tags.satsAmount
import com.vitorpamplona.quartz.openfumes.tags.station

/**
 * OpenFumes claim (kind 1576): the scorer's word that a report won a pledge, so the pledger owes
 * the reporter the pledge's sats. Signed by the scorer, dated like the winning report, so
 * publishing it again gives the same id. The pledger pays it with a NIP-57 zap that tags the
 * claim (`e`) and the reporter (`p`); a zap receipt for it marks it paid. Unpaid after 14 days,
 * it counts against the pledger's record.
 *
 * Tags: `e` with role `pledge` and `report`, `p` with role `pledger` and `reporter`, `station`,
 * `amount` (sats) and `rules`.
 *
 * Not searchable: ids and an amount.
 */
@Immutable
class FuelPledgeClaimEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    EventHintProvider,
    PubKeyHintProvider {
    /** The kind-1575 pledge this claim is for (`e`, role `pledge`). */
    fun pledge(): ClaimEventTag? = tags.claimedPledge()

    fun pledgeId(): HexKey? = tags.claimedPledgeId()

    /** The kind-1573 report that won it (`e`, role `report`). */
    fun report(): ClaimEventTag? = tags.winningReport()

    fun reportId(): HexKey? = tags.winningReportId()

    /** Who promised the sats (`p`, role `pledger`). */
    fun pledger(): ClaimPartyTag? = tags.claimPledger()

    fun pledgerKey(): HexKey? = tags.claimPledgerKey()

    /** Who is owed them (`p`, role `reporter`). */
    fun reporter(): ClaimPartyTag? = tags.claimReporter()

    fun reporterKey(): HexKey? = tags.claimReporterKey()

    fun station() = tags.station()

    /** Whole sats. */
    fun amount() = tags.satsAmount()

    fun rules() = tags.rules()

    /** Whether [now] is past the 14 days a pledger has to pay. */
    fun isOverdue(now: Long) = now - createdAt > TIME_TO_PAY

    override fun eventHints(): List<EventIdHint> = tags.fastMapNotNull(ClaimEventTag::parseAsHint)

    /** `CLAIMED`: the pledge (`e` pledge); `SOURCE`: the report that won it (`e` report). */
    override fun linkedEventIds(): List<HexKey> = listOfPresent(pledgeId(), reportId())

    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(ClaimPartyTag::parseAsHint)

    /** `PAYER`: the pledger (`p` pledger); `PAYEE`: the reporter (`p` reporter). */
    override fun linkedPubKeys(): List<HexKey> = listOfPresent(pledgerKey(), reporterKey())

    companion object {
        const val KIND = 1576
        const val RULES_V1 = "v1"

        /** How long the pledger has to pay, in seconds. */
        const val TIME_TO_PAY = 14L * 24 * 60 * 60

        /** No list for no ids; `listOfNotNull(a, b)` builds one even then. */
        private fun listOfPresent(
            a: HexKey?,
            b: HexKey?,
        ): List<HexKey> =
            when {
                a == null -> if (b == null) emptyList() else listOf(b)
                b == null -> listOf(a)
                else -> listOf(a, b)
            }

        /**
         * A claim in the shape the OpenFumes scorer writes: [report] wins [pledge]. The reporter
         * is the report's author unless the points moved to another key ([reporter]). [sats] is
         * the pledge's amount; throws [IllegalArgumentException] when the pledge has none.
         *
         * The `e` and `p` tags carry the bundles' relay hints, which the scorer leaves empty:
         * with a hint, the claim's id differs from the scorer's. To republish a claim with the
         * same id, use the overload that takes ids.
         */
        fun build(
            pledge: EventHintBundle<FuelPledgeEvent>,
            report: EventHintBundle<FuelPriceReportEvent>,
            reporter: HexKey = report.event.pubKey,
            sats: Long = requireNotNull(pledge.event.amount()) { "The pledge ${pledge.event.id} has no amount" },
            station: String? = pledge.event.station(),
            rules: String = RULES_V1,
            createdAt: Long = report.event.createdAt,
            initializer: TagArrayBuilder<FuelPledgeClaimEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            pledge(pledge.event.id, pledge.relay)
            report(report.event.id, report.relay)
            pledger(pledge.event.pubKey, pledge.authorHomeRelay)
            reporter(reporter, if (reporter == report.event.pubKey) report.authorHomeRelay else null)
            station?.let { station(it) }
            amount(sats)
            rules(rules)
            initializer()
        }

        /**
         * [build] for a caller that holds the pledge and the report by id, dated [createdAt] (the
         * report's). The tags come out in the scorer's order with empty relays, so the same claim
         * signed by the scorer's key gets the scorer's id. Throws [IllegalArgumentException] for
         * [sats] below one.
         */
        fun build(
            pledgeId: HexKey,
            reportId: HexKey,
            pledger: HexKey,
            reporter: HexKey,
            sats: Long,
            createdAt: Long,
            station: String? = null,
            rules: String = RULES_V1,
            initializer: TagArrayBuilder<FuelPledgeClaimEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            pledge(pledgeId)
            report(reportId)
            pledger(pledger)
            reporter(reporter)
            station?.let { station(it) }
            amount(sats)
            rules(rules)
            initializer()
        }
    }
}
