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
package com.vitorpamplona.quartz.nip5aStaticWebsites

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.utils.Hex

/**
 * The left-most DNS label an nsite host serves a site under (NIP-5A, "Address Formats"):
 * `<npub>` for a root site, `<pubkeyB36><dTag>` for a named one and `v<snapshotIdB36>` for a
 * snapshot. A label holds at most 63 characters, so a named site's key is in base36 (always 50
 * characters) rather than an npub, which leaves 13 for the `d` tag.
 */
sealed class NsiteLabel {
    /** The label as a host serves it. */
    abstract fun encode(): String

    /** `<npub>`: the root site (kind 15128) of [pubKey]. */
    class Root(
        val pubKey: HexKey,
    ) : NsiteLabel() {
        override fun encode(): String = NPub.create(pubKey)
    }

    /** `<pubkeyB36><dTag>`: the site (kind 35128) [dTag] of [pubKey]. */
    class Named(
        val pubKey: HexKey,
        val dTag: String,
    ) : NsiteLabel() {
        init {
            require(isValidDTag(dTag)) { "Not an identifier a site label can carry: $dTag" }
        }

        override fun encode(): String = keyToBase36(pubKey) + dTag
    }

    /** `v<snapshotIdB36>`: the manifest snapshot (kind 5128) with id [eventId]. */
    class Snapshot(
        val eventId: HexKey,
    ) : NsiteLabel() {
        override fun encode(): String = SNAPSHOT_PREFIX + keyToBase36(eventId)
    }

    companion object {
        /** The base36 digits of 32 bytes: 36^49 < 2^256 < 36^50. */
        const val BASE36_KEY_LENGTH = 50

        private const val SNAPSHOT_PREFIX = "v"
        private const val DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"
        private val D_TAG = Regex("[a-z0-9-]{1,13}")

        /** Whether [dTag] fits a label: 1 to 13 of `a-z`, `0-9` and `-`, not ending with `-`. */
        fun isValidDTag(dTag: String): Boolean = D_TAG.matches(dTag) && !dTag.endsWith("-")

        /**
         * Reads one DNS label (no dots, any letter case), in NIP-5A's order: an npub, then a
         * snapshot, then a named site. Null when it is none of them, which a host answers as not
         * found. A snapshot can't be mistaken for a named site: a 256-bit key never starts with `v`.
         */
        fun parseOrNull(label: String): NsiteLabel? {
            val text = label.trim().lowercase()
            if (text.startsWith("npub1")) {
                val npub = Nip19Parser.uriToRoute(text)?.entity as? NPub ?: return null
                // The parser is lenient about what follows an npub; a label is only the npub.
                return Root(npub.hex).takeIf { it.encode() == text }
            }
            if (text.length == BASE36_KEY_LENGTH + 1 && text.startsWith(SNAPSHOT_PREFIX)) {
                return base36ToKeyOrNull(text.substring(1))?.let { Snapshot(it) }
            }
            if (text.length <= BASE36_KEY_LENGTH) return null
            val dTag = text.substring(BASE36_KEY_LENGTH)
            if (!isValidDTag(dTag)) return null
            return base36ToKeyOrNull(text.substring(0, BASE36_KEY_LENGTH))?.let { Named(it, dTag) }
        }

        /**
         * A 32-byte key or event id in base36, always [BASE36_KEY_LENGTH] characters: a value small
         * enough for fewer digits gets leading zeros, which decoding needs to find the `d` tag.
         *
         * @throws IllegalArgumentException when [key] is not 32 bytes of hex.
         */
        fun keyToBase36(key: HexKey): String {
            require(Hex.isHex64(key)) { "Not a 32-byte hex key: $key" }
            val bytes = Hex.decode(key)
            val out = CharArray(BASE36_KEY_LENGTH)
            for (position in out.indices.reversed()) {
                // One long division of the big-endian number by 36: the remainder is the next digit.
                var remainder = 0
                for (i in bytes.indices) {
                    val value = (remainder shl 8) or (bytes[i].toInt() and 0xFF)
                    bytes[i] = (value / 36).toByte()
                    remainder = value % 36
                }
                out[position] = DIGITS[remainder]
            }
            return out.concatToString()
        }

        /** The hex key [base36] stands for, or null unless it is 50 lowercase digits of at most 256 bits. */
        fun base36ToKeyOrNull(base36: String): HexKey? {
            if (base36.length != BASE36_KEY_LENGTH) return null
            val bytes = ByteArray(32)
            for (char in base36) {
                val digit = DIGITS.indexOf(char)
                if (digit < 0) return null
                var carry = digit
                for (i in bytes.indices.reversed()) {
                    val value = (bytes[i].toInt() and 0xFF) * 36 + carry
                    bytes[i] = value.toByte()
                    carry = value shr 8
                }
                if (carry != 0) return null
            }
            return Hex.encode(bytes)
        }
    }
}
