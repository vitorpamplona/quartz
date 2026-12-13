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
package com.vitorpamplona.quartz.buzz.lmLiveMentions

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray

/**
 * A relay's NIP-LM **live mentions** descriptor (block/buzz `docs/nips/NIP-LM.md`). Without it, a
 * REQ with `#p` and no `#h` gets only community-global events live, so a client polls for mentions.
 * With it, one REQ marked `#t: ["buzz:mentions"]` gets mentions of up to [maxPValues] pubkeys live
 * from every channel the reader may read ([filter]).
 *
 * A client MUST NOT send the marker to a relay that does not list [EXTENSION]: [from] returns null
 * then, and for an unknown `version` or a marker it does not recognise.
 */
data class LiveMentionsDescriptor(
    val version: Int,
    /** The kinds a marked filter may ask for (Buzz: 9, 40003, 40007, 46010). */
    val kinds: List<Int>,
    val maxPValues: Int,
    val maxSubscriptionsPerConnection: Int,
    val maxHistoryLimit: Int,
) {
    /**
     * The marked filter for mentions of [pubkeys] (at most [maxPValues]) in [kinds] (only advertised
     * ones). It must be the only filter of its REQ; the relay removes the marker before matching, and
     * clamps [limit] to [maxHistoryLimit]. A client deduplicates by id across history and live.
     */
    fun filter(
        pubkeys: List<HexKey>,
        kinds: List<Int> = this.kinds,
        since: Long? = null,
        limit: Int? = null,
    ): Filter {
        require(pubkeys.isNotEmpty() && pubkeys.size <= maxPValues) { "1..$maxPValues pubkeys" }
        val allowed = kinds.filter { it in this.kinds }
        require(allowed.isNotEmpty()) { "no advertised kind among $kinds" }
        return Filter(
            kinds = allowed,
            tags = mapOf("p" to pubkeys, MARKER_TAG to listOf(MARKER_VALUE)),
            since = since,
            limit = limit?.coerceAtMost(maxHistoryLimit),
        )
    }

    /**
     * The history-only read NIP-LM asks clients to keep as a safety net: the same filter without the
     * marker (a `POST /query` or a REQ that also names the channels), because the relay does not
     * signal every live loss.
     */
    fun historyFilter(
        pubkeys: List<HexKey>,
        since: Long? = null,
        limit: Int? = null,
    ) = Filter(kinds = kinds, tags = mapOf("p" to pubkeys), since = since, limit = limit)

    companion object {
        const val EXTENSION = "buzz-live-mentions"
        const val MARKER_TAG = "t"
        const val MARKER_VALUE = "buzz:mentions"

        /** The CLOSED reasons after which a client resubscribes (with jittered backoff). */
        const val UNAVAILABLE = "error: live mention delivery unavailable"
        const val INTERRUPTED = "error: live delivery interrupted; resubscribe"

        fun isMarked(filter: Filter): Boolean = filter.tags?.get(MARKER_TAG)?.contains(MARKER_VALUE) == true

        fun from(info: Nip11RelayInformation?): LiveMentionsDescriptor? {
            if (info == null || !info.supportsExtension(EXTENSION)) return null
            val obj = info.live_mentions as? JsonObject ?: return null
            val version = (obj["version"] as? JsonPrimitive)?.intOrNull ?: return null
            if (version != 1) return null
            val marker = obj["marker"] as? JsonObject
            if (marker != null) {
                val tag = (marker["tag"] as? JsonPrimitive)?.content
                val value = (marker["value"] as? JsonPrimitive)?.content
                if (tag != MARKER_TAG || value != MARKER_VALUE) return null
            }
            val kinds = runCatching { obj["kinds"]!!.jsonArray.map { (it as JsonPrimitive).intOrNull!! } }.getOrNull() ?: return null

            fun int(name: String): Int? = (obj[name] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it > 0 }
            return LiveMentionsDescriptor(
                version = version,
                kinds = kinds,
                maxPValues = int("max_p_values") ?: 256,
                maxSubscriptionsPerConnection = int("max_subscriptions_per_connection") ?: 4,
                maxHistoryLimit = int("max_history_limit") ?: 200,
            )
        }
    }
}
