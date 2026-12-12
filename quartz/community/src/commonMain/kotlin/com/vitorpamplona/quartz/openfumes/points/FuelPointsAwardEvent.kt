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
package com.vitorpamplona.quartz.openfumes.points

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.tags.charger
import com.vitorpamplona.quartz.openfumes.tags.chargerSpeed
import com.vitorpamplona.quartz.openfumes.tags.fuel
import com.vitorpamplona.quartz.openfumes.tags.fuelGrade
import com.vitorpamplona.quartz.openfumes.tags.paymentType
import com.vitorpamplona.quartz.openfumes.tags.rules
import com.vitorpamplona.quartz.openfumes.tags.station

/**
 * OpenFumes points award (kind 1574): points the scorer gave a reporter for one report. Signed by
 * the scorer; a reporter's total is the sum of the awards from the scorer's key under one `rules`
 * version. `created_at` is the report's, so publishing an award again gives the same id.
 *
 * Tags, in the scorer's order: `p` (the reporter), `e` (the report), then `station` and `fuel` for
 * a gas price or a station name (a name award has no `fuel`), or `charger` and `speed` for a
 * charging price; `["payment", "cash"]` for an award on a cash price; `points`, `reason`, `rules`.
 *
 * Not searchable: numbers about another event.
 */
@Immutable
class FuelPointsAwardEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    EventHintProvider {
    /** The reporter the points go to (`p`). After a key move, a later award names the new key. */
    fun reporter(): PTag? = tags.fastFirstNotNullOfOrNull(PTag::parse)

    fun reporterKey(): HexKey? = tags.fastFirstNotNullOfOrNull(PTag::parseKey)

    /** The report that earned the points (`e`): a kind 1573, 1577 or 1579. */
    fun report(): ETag? = tags.fastFirstNotNullOfOrNull(ETag::parse)

    fun reportId(): HexKey? = tags.fastFirstNotNullOfOrNull(ETag::parseId)

    fun station() = tags.station()

    fun fuel() = tags.fuel()

    fun fuelGrade() = tags.fuelGrade()

    fun charger() = tags.charger()

    fun chargerSpeed() = tags.chargerSpeed()

    fun points() = tags.points()

    fun reasonCode() = tags.awardReasonCode()

    fun reason() = tags.awardReason()

    /** The price the award is for: credit without a `payment` tag, null when the tag names an unknown type. */
    fun payment() = tags.paymentType()

    fun rules() = tags.rules()

    /** Whether the award is for a charging price rather than a gas station. */
    fun isCharging() = charger() != null

    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(PTag::parseAsHint)

    /** `AWARDED`: the reporter the points go to (`p`). */
    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(reporterKey())

    override fun eventHints(): List<EventIdHint> = tags.fastMapNotNull(ETag::parseAsHint)

    /** `SOURCE`: the report that earned the points (`e`). */
    override fun linkedEventIds(): List<HexKey> = listOfNotNull(reportId())

    companion object {
        const val KIND = 1574
        const val RULES_V1 = "v1"

        /**
         * An award in the shape the OpenFumes scorer writes, dated like the [report] it is for.
         * Give [station] and [fuel] for a gas price ([fuel] null for a station name), or [charger]
         * and [speed] for a charging price; any other mix throws [IllegalArgumentException].
         *
         * The `e` carries [report]'s relay hint and the `p` [reporter]'s, which the scorer does
         * not write: with a hint, the award's id differs from the scorer's. To republish an
         * award with the same id, use the overload that takes the report's id, with a [PTag]
         * that has no relay.
         */
        fun build(
            reporter: PTag,
            report: EventHintBundle<Event>,
            points: Long,
            reason: AwardReason,
            station: String? = null,
            fuel: String? = null,
            charger: String? = null,
            speed: ChargerSpeed? = null,
            payment: PaymentType = PaymentType.CREDIT,
            rules: String = RULES_V1,
            createdAt: Long = report.event.createdAt,
            initializer: TagArrayBuilder<FuelPointsAwardEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            reporter(reporter)
            report(report)
            fields(station, fuel, charger, speed, points, reason, payment, rules)
            initializer()
        }

        /**
         * [build] for a caller that holds the report by id, dated [createdAt] (the report's).
         * With a [reporter] that has no relay hint, the tags come out in the scorer's order, so
         * the same award signed by the scorer's key gets the scorer's id.
         */
        fun build(
            reporter: PTag,
            reportId: HexKey,
            points: Long,
            reason: AwardReason,
            createdAt: Long,
            station: String? = null,
            fuel: String? = null,
            charger: String? = null,
            speed: ChargerSpeed? = null,
            payment: PaymentType = PaymentType.CREDIT,
            rules: String = RULES_V1,
            initializer: TagArrayBuilder<FuelPointsAwardEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            reporter(reporter)
            report(reportId)
            fields(station, fuel, charger, speed, points, reason, payment, rules)
            initializer()
        }

        private fun TagArrayBuilder<FuelPointsAwardEvent>.fields(
            station: String?,
            fuel: String?,
            charger: String?,
            speed: ChargerSpeed?,
            points: Long,
            reason: AwardReason,
            payment: PaymentType,
            rules: String,
        ) {
            require((station == null) != (charger == null)) { "An award is for a station or a charger" }
            require((charger == null) == (speed == null)) { "A charging award names the charger and its speed" }
            require(charger == null || fuel == null) { "A charging award has no fuel" }
            require(payment == PaymentType.CREDIT || fuel != null) { "Only an award for a fuel price can be for its cash price" }
            val nameAward = reason == AwardReason.STATION_NAME || reason == AwardReason.NAME_CONFIRMATION
            require(station == null || nameAward != (fuel != null)) { "A station award names its fuel, unless it is for the station's name" }
            // The OpenFumes scorer's order: the same award gets the same id.
            station?.let { station(it) }
            charger?.let { charger(it) }
            speed?.let { speed(it) }
            fuel?.let { fuel(it) }
            payment(payment)
            points(points)
            reason(reason)
            rules(rules)
        }
    }
}
