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
package com.vitorpamplona.quartz.openfumes.move.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["p", "<key>", "<relay>", "to"|"from"]`: the other key of a move. The old key's half says
 * `to` the new key; the new key's half says `from` the old one.
 */
@Immutable
data class KeyMoveTag(
    val pubKey: HexKey,
    val relay: NormalizedRelayUrl?,
    val direction: String,
) {
    fun isTo() = direction == TO

    fun isFrom() = direction == FROM

    fun toTagArray() = assemble(pubKey, relay, direction)

    companion object {
        const val TAG_NAME = "p"
        const val TO = "to"
        const val FROM = "from"

        fun isTag(tag: Array<String>) = tag.has(3) && tag[0] == TAG_NAME && Hex.isHexKey(tag[1]) && (tag[3] == TO || tag[3] == FROM)

        fun parse(tag: Array<String>): KeyMoveTag? {
            ensure(isTag(tag)) { return null }
            return KeyMoveTag(tag[1], RelayUrlNormalizer.normalizeHintOrNull(tag[2]), tag[3])
        }

        fun parseKey(tag: Array<String>): HexKey? {
            ensure(isTag(tag)) { return null }
            return tag[1]
        }

        fun parseAsHint(tag: Array<String>): PubKeyHint? {
            ensure(isTag(tag)) { return null }
            ensure(tag[2].isNotEmpty()) { return null }
            val relay = RelayUrlNormalizer.normalizeHintOrNull(tag[2]) ?: return null
            return PubKeyHint(tag[1], relay)
        }

        fun assemble(
            pubKey: HexKey,
            relay: NormalizedRelayUrl?,
            direction: String,
        ) = arrayOf(TAG_NAME, pubKey, relay?.url ?: "", direction)
    }
}
