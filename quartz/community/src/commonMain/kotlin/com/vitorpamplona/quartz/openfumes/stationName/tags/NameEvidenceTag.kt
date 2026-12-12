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
package com.vitorpamplona.quartz.openfumes.stationName.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * How a driver knows a station's name: `["evidence", "sign"]` (they saw it there),
 * `["evidence", "receipt"]` (it is printed on their receipt) or `["evidence", "link", "https://…"]`
 * (a page that shows it). Anyone can give any link: label it with the site it goes to ([host]),
 * and never open it on the reader's behalf.
 */
@Immutable
data class NameEvidenceTag(
    /** [SIGN], [RECEIPT] or [LINK]. */
    val source: String,
    /** The page, for [LINK] evidence: an `https` address [linkHost] accepts, else null. */
    val url: String? = null,
) {
    fun isLink() = source == LINK && url != null

    /** The host the link goes to, such as `example.com`: what to show beside it. Null for a sign or receipt. */
    fun host(): String? = url?.let(::linkHost)

    fun toTagArray() = assemble(source, url)

    companion object {
        const val TAG_NAME = "evidence"
        const val SIGN = "sign"
        const val RECEIPT = "receipt"
        const val LINK = "link"

        /** The longest link OpenFumes accepts. */
        const val MAX_LINK_LENGTH = 500

        private const val HTTPS = "https://"

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME && tag[1].isNotEmpty()

        /** Null for a source other than sign, receipt or link, and for a link [linkHost] refuses. */
        fun parse(tag: Array<String>): NameEvidenceTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return when (tag[1]) {
                SIGN -> NameEvidenceTag(SIGN)
                RECEIPT -> NameEvidenceTag(RECEIPT)
                LINK -> if (tag.has(2) && linkHost(tag[2]) != null) NameEvidenceTag(LINK, tag[2]) else null
                else -> null
            }
        }

        /**
         * The host of a link OpenFumes accepts as evidence, lowercase as written, or null for any
         * other: not `https://`, longer than [MAX_LINK_LENGTH], with a space or control character,
         * with a user name or password before the host (`https://bank.com@evil.example/` goes to
         * `evil.example`), or a host that is empty, has no dot, or has characters other than
         * lowercase letters, digits, `.`, `-` and `_`. Never throws.
         */
        fun linkHost(url: String): String? {
            if (url.length > MAX_LINK_LENGTH || !url.startsWith(HTTPS)) return null
            for (c in url) {
                if (c <= ' ' || c == '\u007F' || c.isWhitespace()) return null
            }
            var end = HTTPS.length
            while (end < url.length && url[end] != '/' && url[end] != '?' && url[end] != '#' && url[end] != '\\') end++
            val authority = url.substring(HTTPS.length, end)
            if ('@' in authority) return null
            val colon = authority.indexOf(':')
            val host = if (colon < 0) authority else authority.substring(0, colon)
            if (colon >= 0) {
                val port = authority.substring(colon + 1)
                if (port.isEmpty() || port.length > 5 || !port.all { it in '0'..'9' }) return null
            }
            if (host.isEmpty() || '.' !in host || host.startsWith('.') || host.endsWith('.')) return null
            if (!host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }) return null
            return host
        }

        /** Throws [IllegalArgumentException] for a [LINK] that [linkHost] refuses, or a link of another source. */
        fun assemble(
            source: String,
            url: String? = null,
        ): Array<String> {
            if (source == LINK || url != null) {
                require(source == LINK) { "Only link evidence carries an address" }
                require(url != null && linkHost(url) != null) { "Not a link OpenFumes accepts: $url" }
                return arrayOf(TAG_NAME, source, url)
            }
            return arrayOf(TAG_NAME, source)
        }

        fun assembleSign() = assemble(SIGN)

        fun assembleReceipt() = assemble(RECEIPT)

        fun assembleLink(url: String) = assemble(LINK, url)
    }
}
