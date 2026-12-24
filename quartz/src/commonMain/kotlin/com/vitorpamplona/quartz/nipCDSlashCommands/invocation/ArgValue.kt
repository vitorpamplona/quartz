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
package com.vitorpamplona.quartz.nipCDSlashCommands.invocation

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType
import com.vitorpamplona.quartz.utils.Hex

/** An argument as its type reads it. */
@Immutable
sealed interface ArgValue {
    data class PubKey(
        val pubKey: HexKey,
        val relays: List<NormalizedRelayUrl> = emptyList(),
    ) : ArgValue

    data class EventId(
        val eventId: HexKey,
        val relays: List<NormalizedRelayUrl> = emptyList(),
    ) : ArgValue

    data class EventAddress(
        val address: Address,
        val relays: List<NormalizedRelayUrl> = emptyList(),
    ) : ArgValue

    data class Relay(
        val url: NormalizedRelayUrl,
    ) : ArgValue

    /** Decimal digits, as written: they may be more than a Long holds. */
    data class Number(
        val digits: String,
    ) : ArgValue

    data class Bool(
        val value: Boolean,
    ) : ArgValue

    /** One of the choices of the definition's `enum`. */
    data class Choice(
        val choice: String,
    ) : ArgValue

    data class Word(
        val word: String,
    ) : ArgValue

    data class Text(
        val text: String,
    ) : ArgValue

    companion object {
        private val TRUE = setOf("true", "yes", "1", "t", "y")
        private val FALSE = setOf("false", "no", "0", "f", "n")

        /** [raw] read as [arg] declares it, or null when it isn't one. Entities may come with or without `nostr:`. */
        fun parse(
            arg: ArgTag,
            raw: String,
        ): ArgValue? {
            if (raw.isEmpty()) return null
            return when (arg.type) {
                ArgType.PUBKEY -> {
                    parsePubKey(raw)
                }

                ArgType.EVENT -> {
                    parseEvent(raw)
                }

                ArgType.ADDRESS -> {
                    (entity(raw) as? NAddress)?.let { EventAddress(Address(it.kind, it.author, it.dTag), it.relay) }
                }

                ArgType.RELAY -> {
                    RelayUrlNormalizer.normalizeOrNull(raw)?.let(::Relay)
                }

                ArgType.NUMBER -> {
                    raw.takeIf { digits -> digits.all { it in '0'..'9' } }?.let(::Number)
                }

                ArgType.BOOL -> {
                    raw.lowercase().let {
                        if (it in TRUE) {
                            Bool(true)
                        } else if (it in FALSE) {
                            Bool(false)
                        } else {
                            null
                        }
                    }
                }

                ArgType.ENUM -> {
                    raw.takeIf { it in arg.choices }?.let(::Choice)
                }

                ArgType.WORD -> {
                    Word(raw)
                }

                ArgType.TEXT -> {
                    Text(raw)
                }
            }
        }

        private fun hexOrNull(raw: String): HexKey? = raw.removePrefix("nostr:").takeIf { it.length == 64 && Hex.isHex64(it) }?.lowercase()

        /** The whole of [raw] as an entity: text around it makes it something else. */
        private fun entity(raw: String) = Nip19Parser.uriToRoute(raw)?.takeIf { it.nip19raw.equals(raw.removePrefix("nostr:"), ignoreCase = true) }?.entity

        private fun parsePubKey(raw: String): PubKey? =
            hexOrNull(raw)?.let { PubKey(it) } ?: when (val entity = entity(raw)) {
                is NPub -> PubKey(entity.hex)
                is NProfile -> PubKey(entity.hex, entity.relay)
                else -> null
            }

        private fun parseEvent(raw: String): EventId? =
            hexOrNull(raw)?.let { EventId(it) } ?: when (val entity = entity(raw)) {
                is NNote -> EventId(entity.hex)
                is NEvent -> EventId(entity.hex, entity.relay)
                else -> null
            }
    }
}
