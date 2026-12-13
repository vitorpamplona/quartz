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
package com.vitorpamplona.quartz.openfumes.claim.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["e", "<id>", "<relay>", "pledge"|"report"]`: the two events a claim joins, told apart by the
 * role in the fourth slot. NIP-10's markers do not cover them, so this reads them itself.
 */
@Immutable
data class ClaimEventTag(
    val eventId: HexKey,
    val relay: NormalizedRelayUrl?,
    val role: String,
) {
    fun toTagArray() = assemble(eventId, relay, role)

    companion object {
        const val TAG_NAME = "e"
        const val PLEDGE = "pledge"
        const val REPORT = "report"

        fun isTag(tag: Array<String>) = tag.has(3) && tag[0] == TAG_NAME && Hex.isHexKey(tag[1])

        fun parse(tag: Array<String>): ClaimEventTag? {
            ensure(tag.has(3)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(Hex.isHexKey(tag[1])) { return null }
            ensure(tag[3].isNotEmpty()) { return null }
            return ClaimEventTag(tag[1], RelayUrlNormalizer.normalizeHintOrNull(tag[2]), tag[3])
        }

        /** The id of the `e` whose role is [role], without building the tag. */
        fun parseId(
            tag: Array<String>,
            role: String,
        ): HexKey? {
            ensure(tag.has(3)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(Hex.isHexKey(tag[1])) { return null }
            ensure(tag[3] == role) { return null }
            return tag[1]
        }

        fun parsePledgeId(tag: Array<String>) = parseId(tag, PLEDGE)

        fun parseReportId(tag: Array<String>) = parseId(tag, REPORT)

        fun parseAsHint(tag: Array<String>): EventIdHint? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].length == 64) { return null }
            ensure(tag[2].isNotEmpty()) { return null }
            val relay = RelayUrlNormalizer.normalizeHintOrNull(tag[2]) ?: return null
            return EventIdHint(tag[1], relay)
        }

        fun assemble(
            eventId: HexKey,
            relay: NormalizedRelayUrl?,
            role: String,
        ) = arrayOf(TAG_NAME, eventId, relay?.url ?: "", role)
    }
}
