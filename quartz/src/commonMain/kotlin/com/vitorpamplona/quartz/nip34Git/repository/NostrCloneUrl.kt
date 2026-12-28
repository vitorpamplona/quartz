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
package com.vitorpamplona.quartz.nip34Git.repository

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress

/**
 * NIP-34 `nostr://` clone URLs, which `git clone` resolves through a git-remote-nostr
 * helper (ngit): `nostr://<npub>/<identifier>` or, with a relay hint,
 * `nostr://<npub>/<relay-hint>/<identifier>`. The relay hint drops a `wss://` scheme
 * (any other scheme is kept) and both it and the identifier are percent-encoded per
 * RFC 3986, as the spec's examples show.
 */
object NostrCloneUrl {
    fun build(
        npub: String,
        identifier: String,
        relayHint: String? = null,
    ): String {
        val hint =
            relayHint
                ?.trim()
                ?.removePrefix("wss://")
                ?.trimEnd('/')
                ?.ifEmpty { null }
        return if (hint != null) {
            "nostr://$npub/${percentEncode(hint)}/${percentEncode(identifier)}"
        } else {
            "nostr://$npub/${percentEncode(identifier)}"
        }
    }

    /** The repository a `nostr://` URL names ([parse]). */
    class Reference(
        /** Whose announcement it is, as the URL has it: an npub or a NIP-05 address to resolve. The hex pubkey for an naddr. */
        val owner: String,
        /** The announcement's `d` tag, decoded. */
        val identifier: String,
        /** Where to look for the announcement: the URL's relay hint, or those in its naddr. */
        val relays: List<NormalizedRelayUrl>,
    )

    /**
     * Reads the three forms of NIP-34, `nostr://<naddr>`, `nostr://<owner>/<identifier>` and
     * `nostr://<owner>/<relay-hint>/<identifier>`, or returns null for anything else, an naddr of
     * another kind included. A relay hint without a scheme is a `wss://` one; one that is not a
     * relay URL is left out. The owner is not checked: it may need a NIP-05 lookup.
     */
    fun parse(url: String): Reference? {
        val trimmed = url.trim()
        if (!trimmed.startsWith(SCHEME, ignoreCase = true)) return null
        val parts = trimmed.substring(SCHEME.length).removeSuffix("/").split('/')
        val owner = parts[0]
        if (owner.isEmpty()) return null

        if (parts.size == 1) {
            val parsed = Nip19Parser.uriToRoute(owner)?.takeIf { it.nip19raw.length == owner.length }
            val address = parsed?.entity as? NAddress ?: return null
            return if (address.kind == GitRepositoryEvent.KIND) Reference(address.author, address.dTag, address.relay) else null
        }
        if (parts.size > 3) return null

        val identifier = percentDecode(parts.last())?.ifEmpty { null } ?: return null
        val relays =
            if (parts.size == 3) {
                val hint = percentDecode(parts[1]) ?: return null
                listOfNotNull(RelayUrlNormalizer.normalizeOrNull(if ("://" in hint) hint else "wss://$hint"))
            } else {
                emptyList()
            }
        return Reference(owner, identifier, relays)
    }

    /** Undoes [percentEncode]; null when an escape is malformed or the bytes are not UTF-8. */
    fun percentDecode(value: String): String? {
        if ('%' !in value) return value
        val bytes = value.encodeToByteArray()
        val out = ByteArray(bytes.size)
        var size = 0
        var i = 0
        while (i < bytes.size) {
            if (bytes[i] == '%'.code.toByte()) {
                if (i + 2 >= bytes.size) return null
                val high = bytes[i + 1].toInt().toChar().digitToIntOrNull(16) ?: return null
                val low = bytes[i + 2].toInt().toChar().digitToIntOrNull(16) ?: return null
                out[size++] = ((high shl 4) or low).toByte()
                i += 3
            } else {
                out[size++] = bytes[i++]
            }
        }
        return try {
            out.decodeToString(0, size, throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            null
        }
    }

    /** RFC 3986 percent-encoding of everything but the unreserved set (`A-Z a-z 0-9 - . _ ~`). */
    fun percentEncode(value: String): String {
        val out = StringBuilder()
        for (byte in value.encodeToByteArray()) {
            val c = byte.toInt() and 0xFF
            val char = c.toChar()
            if (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char == '-' || char == '.' || char == '_' || char == '~') {
                out.append(char)
            } else {
                out.append('%')
                out.append(HEX[c shr 4])
                out.append(HEX[c and 0x0F])
            }
        }
        return out.toString()
    }

    private const val SCHEME = "nostr://"
    private const val HEX = "0123456789ABCDEF"
}
