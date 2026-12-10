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
package com.vitorpamplona.quartz.openfumes.pledge

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.openfumes.tags.fuel
import com.vitorpamplona.quartz.openfumes.tags.fuelGrade
import com.vitorpamplona.quartz.openfumes.tags.satsAmount
import com.vitorpamplona.quartz.openfumes.tags.station
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes pledge (kind 1575): a promise to pay sats to whoever first reports a price at a
 * station before [expiresAt]. Signed by the pledger. It is a promise, not escrow: the scorer
 * publishes a claim ([com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent]) and the
 * pledger's own wallet pays it with a zap. A NIP-09 deletion from the pledger cancels it until a
 * claim exists.
 *
 * Tags: `station`, `g`, optional `fuel` (any fuel wins without it), `amount` in whole sats (21 to
 * 50,000), `expires_at` (up to 30 days on). `content` may hold a short note, which is searchable.
 */
@Immutable
class FuelPledgeEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    SearchableEvent {
    override fun indexableContent() = content

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        visitor.visit(content)
    }

    fun station() = tags.station()

    fun geohash() = tags.getGeoHash()

    /** The fuel the pledge is for, or null when any fuel wins it. */
    fun fuel() = tags.fuel()

    fun fuelGrade() = tags.fuelGrade()

    /** Whole sats. */
    fun amount() = tags.satsAmount()

    fun expiresAt() = tags.pledgeExpiresAt()

    fun isExpired(now: Long = TimeUtils.now()) = expiresAt()?.let { now >= it } ?: false

    fun note() = content.ifBlank { null }

    fun alt() = tags.fastFirstNotNullOfOrNull(AltTag::parse)

    companion object {
        const val KIND = 1575
        const val MIN_SATS = 21L
        const val MAX_SATS = 50_000L

        /** The longest a pledge may run. The OpenFumes form defaults to 7 days. */
        const val MAX_LIFETIME = 30L * TimeUtils.ONE_DAY

        fun build(
            station: String,
            geohash: String,
            sats: Long,
            expiresAt: Long,
            fuel: String? = null,
            note: String = "",
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelPledgeEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, note, createdAt) {
            station(station)
            stationGeohash(geohash)
            fuel?.let { fuel(it) }
            amount(sats)
            expiresAt(expiresAt)
            initializer()
        }
    }
}
