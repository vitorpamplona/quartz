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
package com.vitorpamplona.quartz.nip01Core.relay.client.pool

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log

/**
 * This map without the filters that can match nothing ([Filter.matchesNothing]): NIP-01 asks clients
 * not to send empty lists, and relays that predate that rule read them as "no constraint" and answer
 * with everything. A relay left with no filter is not asked at all. The same map when nothing goes.
 */
internal fun Map<NormalizedRelayUrl, List<Filter>>.withoutUnmatchable(): Map<NormalizedRelayUrl, List<Filter>> {
    if (values.none { filters -> filters.any { it.matchesNothing() } }) return this
    val kept = LinkedHashMap<NormalizedRelayUrl, List<Filter>>(size)
    for ((relay, filters) in this) {
        val matchable = filters.filterNot { it.matchesNothing() }
        if (matchable.size < filters.size) {
            Log.w("FilterError") { "Not sending ${filters.size - matchable.size} filter(s) that can't match anything to ${relay.url}" }
        }
        if (matchable.isNotEmpty() || filters.isEmpty()) kept[relay] = matchable
    }
    return kept
}
