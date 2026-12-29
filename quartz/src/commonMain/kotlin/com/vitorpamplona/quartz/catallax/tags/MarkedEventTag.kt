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
package com.vitorpamplona.quartz.catallax.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/**
 * A Catallax `e`: `["e", <id>, <relay>?, <marker>?]`. The markers are the apps' own words, not
 * NIP-10's: `zap` and `nutzap` (an escrow payment), `bid`, `conclusion`, `contribution`. An
 * empty or missing marker reads as null.
 */
@Immutable
data class CatallaxEventRef(
    val eventId: HexKey,
    val relayHint: NormalizedRelayUrl?,
    val marker: String?,
)

class MarkedEventTag {
    companion object {
        const val TAG_NAME = "e"

        const val ZAP = "zap"
        const val NUTZAP = "nutzap"
        const val BID = "bid"
        const val CONCLUSION = "conclusion"
        const val CONTRIBUTION = "contribution"

        fun parse(tag: Array<String>): CatallaxEventRef? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].length == 64 && Hex.isHex64(tag[1])) { return null }
            val relay = if (tag.has(2)) RelayUrlNormalizer.normalizeHintOrNull(tag[2]) else null
            val marker = if (tag.has(3)) tag[3].ifEmpty { null } else null
            return CatallaxEventRef(tag[1], relay, marker)
        }

        fun assemble(
            eventId: HexKey,
            relay: NormalizedRelayUrl?,
            marker: String?,
        ) = if (marker == null) arrayOf(TAG_NAME, eventId, relay?.url ?: "") else arrayOf(TAG_NAME, eventId, relay?.url ?: "", marker)
    }
}

/** Every `e`, with its marker. */
fun TagArray.eventRefs() = fastMapNotNull(MarkedEventTag::parse)

/** The ids of the `e` tags whose marker is one of [markers]; `null` in it matches an unmarked `e`. */
fun TagArray.eventIdsMarked(markers: Set<String?>): List<HexKey> = fastMapNotNull { tag -> MarkedEventTag.parse(tag)?.takeIf { it.marker in markers }?.eventId }
