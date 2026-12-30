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
package com.vitorpamplona.quartz.catallax.task.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/**
 * What a curation task asks workers to add to, from canvasstr.org and Gleaner (not in the draft):
 * `["target", <kind:pubkey:d>, <relay>, <type>, <event id>?]`. Seen with a Decentralized List
 * header (39998, type `item`: add items to it) and with a Brainstorm tag (39999, type
 * `profile-tag`: tag npubs with it, [eventId] its version).
 */
@Immutable
data class CatallaxTarget(
    val address: Address,
    val relayHint: NormalizedRelayUrl?,
    val type: String?,
    val eventId: HexKey?,
) {
    fun addressId() = address.toValue()

    companion object {
        const val TYPE_ITEM = "item"
        const val TYPE_PROFILE_TAG = "profile-tag"
    }
}

class TargetTag {
    companion object {
        const val TAG_NAME = "target"

        fun parse(tag: Array<String>): CatallaxTarget? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            val address = AddressSerializer.parse(tag[1]) ?: return null
            val relay = if (tag.has(2)) RelayUrlNormalizer.normalizeHintOrNull(tag[2]) else null
            val type = if (tag.has(3)) tag[3].ifEmpty { null } else null
            val eventId = if (tag.has(4) && tag[4].length == 64 && Hex.isHex64(tag[4])) tag[4] else null
            return CatallaxTarget(address, relay, type, eventId)
        }

        fun assemble(target: CatallaxTarget): Array<String> {
            val base = arrayOf(TAG_NAME, target.addressId(), target.relayHint?.url ?: "", target.type ?: "")
            return if (target.eventId != null) base.plusElement(target.eventId) else base
        }
    }
}
