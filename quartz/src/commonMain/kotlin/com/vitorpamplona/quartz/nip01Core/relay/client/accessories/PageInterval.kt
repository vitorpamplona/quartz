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
package com.vitorpamplona.quartz.nip01Core.relay.client.accessories

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The pause a paged walk makes between two pages of the same relay, for a relay that limits how
 * often it is asked. It is a coroutine-context element, so it reaches every walk of the
 * [fetchAllPages] family started under it, the pooled and resuming ones included:
 *
 * ```
 * withContext(PageInterval(500.milliseconds)) { client.fetchAllPages(relay, filters) { … } }
 * ```
 *
 * No REQ after the first is sent to a relay until [interval] has passed since its last page ended.
 * Relays are paced apart, so a pool of them still runs in parallel. The pause is before the REQ, so
 * it does not count against the page's idle timeout.
 */
class PageInterval(
    val interval: Duration,
) : AbstractCoroutineContextElement(PageInterval) {
    companion object Key : CoroutineContext.Key<PageInterval>

    private val mutex = Mutex()
    private val lastPageEnd = HashMap<NormalizedRelayUrl, TimeMark>()

    internal suspend fun beforePage(relay: NormalizedRelayUrl) {
        val ended = mutex.withLock { lastPageEnd[relay] } ?: return
        val left = interval - ended.elapsedNow()
        if (left.isPositive()) delay(left)
    }

    internal suspend fun afterPage(relay: NormalizedRelayUrl) {
        val now = TimeSource.Monotonic.markNow()
        mutex.withLock { lastPageEnd[relay] = now }
    }
}
