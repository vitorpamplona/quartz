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
package com.vitorpamplona.quartz.buzz.slSendLater

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull

/**
 * A relay's NIP-SL `send_later` descriptor (NIP-11), read only when the document lists
 * [EXTENSION], has a 64-hex `self`, `v` is 1 and every member has the right type: otherwise the
 * client treats it as absent, must not publish a 30360 and must not offer send later.
 */
data class SendLaterDescriptor(
    /** The relay's `self` key: statuses are accepted only from it. */
    val relayKey: HexKey,
    /** Accepting new sends and replacements (cancels are always taken). */
    val accepting: Boolean,
    /** The kinds a scheduled message may have (Buzz: kind 9). */
    val kinds: List<Int>,
    val maxNotBeforeDelta: Long,
    val maxPending: Int,
    val releaseWindow: Long,
    val textRetention: Long,
    val statusRetention: Long,
    val maxContentLen: Long,
) {
    /** Whether a message dated [notBefore] fits the relay's window at [now] (NIP-SL check 9). */
    fun accepts(
        notBefore: Long,
        now: Long,
    ) = notBefore >= now - PAST_TOLERANCE_SECS && notBefore <= now + maxNotBeforeDelta

    companion object {
        const val EXTENSION = "nip-sl"

        /** Slack the relay gives a `not_before` in the past (NIP-SL check 9). */
        const val PAST_TOLERANCE_SECS = 60L

        private val HEX64 = Regex("^[0-9a-f]{64}$")

        fun from(info: Nip11RelayInformation?): SendLaterDescriptor? {
            if (info == null || !info.supportsExtension(EXTENSION)) return null
            val self = info.self?.takeIf { HEX64.matches(it) } ?: return null
            val obj = info.send_later as? JsonObject ?: return null
            if ((obj["v"] as? JsonPrimitive)?.intOrNull != 1) return null
            val accepting = (obj["accepting"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return null
            val kinds = runCatching { obj["kinds"]!!.jsonArray.map { (it as JsonPrimitive).intOrNull!! } }.getOrNull() ?: return null
            val lim = obj["limitation"] as? JsonObject ?: return null

            fun limit(name: String): Long? = (lim[name] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it > 0 }
            return SendLaterDescriptor(
                relayKey = self,
                accepting = accepting,
                kinds = kinds,
                maxNotBeforeDelta = limit("max_not_before_delta") ?: return null,
                maxPending = limit("max_pending")?.toInt() ?: return null,
                releaseWindow = limit("release_window") ?: return null,
                textRetention = limit("text_retention") ?: return null,
                statusRetention = limit("status_retention") ?: return null,
                maxContentLen = limit("max_content_len") ?: return null,
            )
        }

        /**
         * The one live subscription a client follows its sends with: its own instructions and the
         * statuses addressed to it. Also the complete read after a reconnect (no `since`).
         */
        fun followFilters(
            author: HexKey,
            limit: Int? = null,
        ) = listOf(
            Filter(kinds = listOf(ScheduledSendEvent.KIND), authors = listOf(author), limit = limit),
            Filter(kinds = listOf(ScheduledSendStatusEvent.KIND), tags = mapOf("p" to listOf(author)), limit = limit),
        )
    }
}
