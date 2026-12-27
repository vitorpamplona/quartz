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
package com.vitorpamplona.quartz.nip05DnsIdentifiers

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.CancellationException

/**
 * A user [resolveUserOrNull] found: the 64-hex [pubkey] and the [relays] its source named for it,
 * the hints of an `nprofile1…` or the `relays` of a NIP-05 document. Empty when it named none.
 */
class ResolvedUser(
    val pubkey: HexKey,
    val relays: List<NormalizedRelayUrl>,
)

/**
 * Resolve any user identifier the UI or a CLI might throw at us to a 64-hex
 * Nostr pubkey. Accepts:
 *
 *  - raw 64-hex pubkey
 *  - bech32 `npub1…`
 *  - bech32 `nprofile1…`           (extracts the pubkey component)
 *  - bech32 `nsec1…`                (derives the public key from the secret)
 *  - NIP-05 internet identifier (`name@domain.tld` or bare domain, the domain's `_` account)
 *
 * A bech32 code may carry a `nostr:` or `@` in front (and an address an `@`), and otherwise must be
 * the whole input: text that merely contains one (`~npub1…/friend`) names someone else, or nobody.
 *
 * Returns null when the input doesn't match any of the above or when a NIP-05
 * lookup fails (network error, no match on server). Throws only on
 * [CancellationException] so callers can still use structured concurrency.
 *
 * Pass a non-null [nip05Client] to enable NIP-05 resolution. When it's null,
 * NIP-05-shaped inputs fall through and this returns null — that's the right
 * behaviour for call sites that don't have HTTP access (e.g. a pure-offline
 * context).
 */
suspend fun resolveUserHexOrNull(
    input: String,
    nip05Client: INip05Client? = null,
): HexKey? = resolveUserOrNull(input, nip05Client)?.pubkey

/**
 * [resolveUserHexOrNull], keeping the relays the identifier came with: an `nprofile1…`'s hints or
 * the ones the NIP-05 document lists for the user. Same inputs, same nulls.
 */
suspend fun resolveUserOrNull(
    input: String,
    nip05Client: INip05Client? = null,
): ResolvedUser? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null

    // Keys first: they are pure and synchronous, and never cost a lookup.
    resolveKeyOrNull(trimmed)?.let { return it }

    if (nip05Client == null) return null
    val id = Nip05Id.parseLenient(trimmed.removePrefix("@")) ?: return null
    return try {
        nip05Client.get(id)?.let { info ->
            ResolvedUser(info.pubkey, info.relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.distinct())
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }
}

/** The key [value] is, all of it: 64 hex, or a bech32 code after an optional `nostr:` and `@`. */
private fun resolveKeyOrNull(value: String): ResolvedUser? {
    if (Hex.isHexKey(value)) return ResolvedUser(value.lowercase(), emptyList())

    val code = (if (value.startsWith("nostr:", ignoreCase = true)) value.substring(6) else value).removePrefix("@")
    // The parser finds a code anywhere in a text, which is right for notes and wrong here.
    val parsed = Nip19Parser.uriToRoute(code)?.takeIf { it.nip19raw.length == code.length } ?: return null

    val user =
        when (val entity = parsed.entity) {
            is NPub -> ResolvedUser(entity.hex, emptyList())
            is NProfile -> ResolvedUser(entity.hex, entity.relay)
            is NSec -> ResolvedUser(entity.toPubKeyHex(), emptyList())
            else -> null
        }
    return user?.takeIf { it.pubkey.length == 64 }
}
