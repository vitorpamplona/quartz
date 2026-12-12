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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReasonTag
import com.vitorpamplona.quartz.openfumes.points.tags.PointsTag
import com.vitorpamplona.quartz.openfumes.tags.ChargerTag
import com.vitorpamplona.quartz.openfumes.tags.FuelTag
import com.vitorpamplona.quartz.openfumes.tags.PaymentTag
import com.vitorpamplona.quartz.openfumes.tags.RulesTag
import com.vitorpamplona.quartz.openfumes.tags.SpeedTag
import com.vitorpamplona.quartz.openfumes.tags.StationTag

fun TagArrayBuilder<FuelPointsAwardEvent>.reporter(reporter: PTag) = addUnique(reporter.toTagArray())

/** The report that earned the award, without a relay or author: the scorer writes `["e", id]`. */
fun TagArrayBuilder<FuelPointsAwardEvent>.report(reportId: HexKey) = addUnique(ETag.assemble(reportId, null, null))

fun TagArrayBuilder<FuelPointsAwardEvent>.report(report: EventHintBundle<*>) = addUnique(ETag.assemble(report.event.id, report.relay, null))

fun TagArrayBuilder<FuelPointsAwardEvent>.station(stationId: String) = addUnique(StationTag.assemble(stationId))

fun TagArrayBuilder<FuelPointsAwardEvent>.fuel(fuel: String) = addUnique(FuelTag.assemble(fuel))

fun TagArrayBuilder<FuelPointsAwardEvent>.charger(chargerId: String) = addUnique(ChargerTag.assemble(chargerId))

fun TagArrayBuilder<FuelPointsAwardEvent>.speed(speed: ChargerSpeed) = addUnique(SpeedTag.assemble(speed.code))

fun TagArrayBuilder<FuelPointsAwardEvent>.points(points: Long) = addUnique(PointsTag.assemble(points))

fun TagArrayBuilder<FuelPointsAwardEvent>.reason(reason: AwardReason) = addUnique(AwardReasonTag.assemble(reason))

/** Only a cash award is tagged: without it an award is for the credit price. */
fun TagArrayBuilder<FuelPointsAwardEvent>.payment(payment: PaymentType) = if (payment == PaymentType.CASH) addUnique(PaymentTag.assemble(payment.code)) else this

fun TagArrayBuilder<FuelPointsAwardEvent>.rules(version: String) = addUnique(RulesTag.assemble(version))
