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
package com.vitorpamplona.quartz.openfumes.stationName

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip31Alts.AltTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.openfumes.stationName.tags.NameEvidenceTag
import com.vitorpamplona.quartz.openfumes.tags.station
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes station name (kind 1577): what a driver says a gas station is called, for the
 * stations OpenStreetMap has no name or brand for. One vote per driver per station; a later one
 * replaces it, and a name counts as confirmed once two drivers give the same one. Searchable by
 * the name.
 *
 * Tags: `station`, `g`, `name` (up to 60 characters, not a web address), `evidence` (`sign`,
 * `receipt` or `link` with an https address), `client` and `alt`.
 */
@Immutable
class FuelStationNameEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    SearchableEvent {
    override fun indexableContent() = name() ?: ""

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        visitor.visit(name())
    }

    fun station() = tags.station()

    fun geohash() = tags.getGeoHash()

    /** The name, or null when it is missing or not one OpenFumes takes ([isValidName]). */
    fun name() = tags.stationName()?.takeIf(::isValidName)

    fun evidence(): List<NameEvidenceTag> = tags.nameEvidence()

    /** The pages given to check the name by. Show the site each goes to ([NameEvidenceTag.linkHost]); never fetch them. */
    fun links(): List<String> = evidence().mapNotNull { it.url }

    fun alt() = tags.fastFirstNotNullOfOrNull(AltTag::parse)

    companion object {
        const val KIND = 1577

        /** The longest name, in characters (code points). */
        const val MAX_NAME_LENGTH = 60

        /**
         * Whether [name] can be a station's name as OpenFumes writes one: not blank, no leading,
         * trailing or doubled space, no control character, at most [MAX_NAME_LENGTH] characters,
         * and not a web address (`http:`, `https:` or `www.` anywhere). OpenFumes also normalizes
         * names to NFKC and drops symbols and pictures; this does not check that.
         */
        fun isValidName(name: String): Boolean {
            if (name.isBlank() || name[0] == ' ' || name[name.length - 1] == ' ' || "  " in name) return false
            var codePoints = 0
            for (i in name.indices) {
                val c = name[i]
                if (c.isISOControl() || (c.isWhitespace() && c != ' ')) return false
                // A low surrogate after a high one is the second half of one character.
                if (!(c.isLowSurrogate() && i > 0 && name[i - 1].isHighSurrogate())) codePoints++
            }
            if (codePoints > MAX_NAME_LENGTH) return false
            return !name.contains("http:", ignoreCase = true) &&
                !name.contains("https:", ignoreCase = true) &&
                !name.contains("www.", ignoreCase = true)
        }

        fun build(
            station: String,
            geohash: String,
            name: String,
            evidence: NameEvidenceTag,
            alt: String? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelStationNameEvent>.() -> Unit = {},
        ): EventTemplate<FuelStationNameEvent> {
            require(isValidName(name)) { "Not a station name OpenFumes takes: $name" }
            return eventTemplate(KIND, "", createdAt) {
                station(station)
                stationGeohash(geohash)
                name(name)
                evidence(evidence)
                alt?.let { alt(it) }
                initializer()
            }
        }
    }
}
