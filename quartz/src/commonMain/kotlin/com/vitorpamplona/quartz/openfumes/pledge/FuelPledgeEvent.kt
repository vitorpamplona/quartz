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
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip19Bech32.addressHints
import com.vitorpamplona.quartz.nip19Bech32.addressIds
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.eventHints
import com.vitorpamplona.quartz.nip19Bech32.eventIds
import com.vitorpamplona.quartz.nip19Bech32.pubKeyHints
import com.vitorpamplona.quartz.nip19Bech32.pubKeys
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.openfumes.tags.fuel
import com.vitorpamplona.quartz.openfumes.tags.fuelGrade
import com.vitorpamplona.quartz.openfumes.tags.satsAmount
import com.vitorpamplona.quartz.openfumes.tags.station
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.Volatile

/**
 * OpenFumes pledge (kind 1575): a promise to pay sats to whoever first reports a price at a
 * station before [expiresAt]. Signed by the pledger. It is a promise, not escrow: the scorer
 * publishes a claim ([com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent]) and the
 * pledger's own wallet pays it with a zap. A NIP-09 deletion from the pledger cancels it until a
 * claim exists.
 *
 * Tags: `station`, `g`, optional `fuel` (any fuel wins without it), `amount` in whole sats (21 to
 * 50,000), `expires_at` (up to 30 days on). `content` may hold a short note, which is searchable
 * and whose `nostr:` URIs are its only Nostr references.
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
    SearchableEvent,
    PubKeyHintProvider,
    EventHintProvider,
    AddressHintProvider {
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

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var citedNIP19Cache: List<Entity>? = null

    /** NIP-19 entities cited as `nostr:` URIs in the note, parsed once. */
    fun citedNIP19(): List<Entity> = citedNIP19Cache ?: findNostrUris(content).also { citedNIP19Cache = it }

    // The note is the only source: the tags hold a station, a geohash and numbers.
    override fun pubKeyHints(): List<PubKeyHint> = citedNIP19().pubKeyHints()

    /** `MENTION`: users cited in the note (`nostr:` URIs). */
    override fun linkedPubKeys(): List<HexKey> = citedNIP19().pubKeys()

    override fun eventHints(): List<EventIdHint> = citedNIP19().eventHints()

    /** `MENTION`: events cited in the note (`nostr:` URIs). */
    override fun linkedEventIds(): List<HexKey> = citedNIP19().eventIds()

    override fun addressHints(): List<AddressHint> = citedNIP19().addressHints()

    /** `MENTION`: addresses cited in the note (`nostr:` URIs). */
    override fun linkedAddressIds(): List<String> = citedNIP19().addressIds()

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
