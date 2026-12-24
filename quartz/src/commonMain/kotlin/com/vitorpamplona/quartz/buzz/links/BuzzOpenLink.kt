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
package com.vitorpamplona.quartz.buzz.links

/**
 * A Buzz navigation link on the relay's https front: `https://<host>/open/<rest>`, which the
 * relay's page hands to the Buzz app as `buzz://<rest>` (block/buzz `9043b510f`,
 * `web/src/features/open/open-link.ts`). Only the two forms that name a channel are read here:
 *
 * - `/open/channel/<channel>[/<message>]`
 * - `/open/message?channel=<channel>&id=<message>[&thread=<root>]`
 *
 * The repo, pr, issue and `dm/new` forms are left to the browser. Buzz channel ids are UUIDs, and
 * message ids 64-character hex, as the relay's page requires.
 */
data class BuzzOpenLink(
    /** The relay's authority (`host[:port]`), from the link. */
    val host: String,
    /** False for an `http://` link, which a `ws://` relay (dev and test) mints. */
    val secure: Boolean,
    /** The channel's NIP-29 group id. */
    val channelId: String,
    /** The message the link points at, if any. */
    val messageId: String? = null,
    /** The thread root of [messageId], if the link names one. */
    val threadId: String? = null,
) {
    /** The relay this link's channel lives on. */
    fun relayUrl(): String = (if (secure) "wss://" else "ws://") + host

    /**
     * The link as a url, the inverse of [parse]: `/open/channel/<channel>[/<message>]`, or the
     * `/open/message?channel=…&id=…&thread=…` form when it names a [threadId].
     */
    fun toUrl(): String {
        val base = (if (secure) "https://" else "http://") + host + MARKER
        return if (messageId != null && threadId != null) {
            base + "message?channel=" + channelId + "&id=" + messageId + "&thread=" + threadId
        } else if (messageId != null) {
            base + "channel/" + channelId + "/" + messageId
        } else {
            base + "channel/" + channelId
        }
    }

    companion object {
        const val MARKER = "/open/"

        /**
         * The link to [channelId] (and optionally [messageId] in thread [threadId]) on the Buzz relay
         * [relayUrl], or null when [relayUrl] is not a `ws://` or `wss://` url. A `ws://` relay (dev
         * and test) serves its front over `http://`.
         */
        fun of(
            relayUrl: String,
            channelId: String,
            messageId: String? = null,
            threadId: String? = null,
        ): BuzzOpenLink? {
            val secure =
                when {
                    relayUrl.startsWith("wss://", ignoreCase = true) -> true
                    relayUrl.startsWith("ws://", ignoreCase = true) -> false
                    else -> return null
                }
            val host =
                relayUrl
                    .substringAfter("://")
                    .substringBefore('/')
                    .substringBefore('?')
                    .ifEmpty { return null }
            return BuzzOpenLink(host, secure, channelId, messageId, if (messageId != null) threadId else null)
        }

        private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
        private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")

        /** Parses [url], or returns null when it is not an `/open/` link to a channel or message. */
        fun parse(url: String): BuzzOpenLink? {
            val trimmed = url.trim()
            val secure =
                when {
                    trimmed.startsWith("https://", ignoreCase = true) -> true
                    trimmed.startsWith("http://", ignoreCase = true) -> false
                    else -> return null
                }
            val afterScheme = trimmed.substringAfter("//")
            val marker = afterScheme.indexOf(MARKER)
            if (marker <= 0) return null
            val host = afterScheme.substring(0, marker)
            if ('/' in host || '?' in host || '#' in host) return null

            val rest = afterScheme.substring(marker + MARKER.length).substringBefore('#')
            val path = rest.substringBefore('?')
            val query = if ('?' in rest) rest.substringAfter('?') else ""
            val segments = path.split('/')
            return when (segments.first()) {
                "channel" -> channelForm(host, secure, segments.drop(1), query)
                "message" -> messageForm(host, secure, segments.drop(1), query)
                else -> null
            }
        }

        private fun channelForm(
            host: String,
            secure: Boolean,
            segments: List<String>,
            query: String,
        ): BuzzOpenLink? {
            if (query.isNotEmpty() || segments.size !in 1..2) return null
            val channel = segments[0].takeIf { UUID.matches(it) } ?: return null
            val message = segments.getOrNull(1)?.let { if (HEX_64.matches(it)) it.lowercase() else return null }
            return BuzzOpenLink(host, secure, channel.lowercase(), message)
        }

        private fun messageForm(
            host: String,
            secure: Boolean,
            segments: List<String>,
            query: String,
        ): BuzzOpenLink? {
            if (segments.any { it.isNotEmpty() } || segments.size > 1) return null
            val params = query.split('&').filter { it.isNotEmpty() }.map { it.substringBefore('=') to it.substringAfter('=', "") }

            fun only(key: String): String? = params.filter { it.first == key }.let { if (it.size == 1) it[0].second else null }
            if (params.any { it.first !in MESSAGE_KEYS }) return null
            val channel = only("channel")?.takeIf { UUID.matches(it) } ?: return null
            val id = only("id")?.takeIf { HEX_64.matches(it) } ?: return null
            val threadCount = params.count { it.first == "thread" }
            val thread =
                when (threadCount) {
                    0 -> null
                    1 -> only("thread")?.takeIf { HEX_64.matches(it) } ?: return null
                    else -> return null
                }
            return BuzzOpenLink(host, secure, channel.lowercase(), id.lowercase(), thread?.lowercase())
        }

        private val MESSAGE_KEYS = setOf("channel", "id", "thread")
    }
}
