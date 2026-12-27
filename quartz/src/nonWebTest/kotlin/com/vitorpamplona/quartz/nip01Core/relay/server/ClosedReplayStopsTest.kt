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
package com.vitorpamplona.quartz.nip01Core.relay.server

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RawEvent
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A replay whose client has gone stops at the next row. Left to run, one closed `{}` REQ kept a
 * reader connection scanning the whole database for nobody.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClosedReplayStopsTest {
    private class CountingStore(
        val inner: IEventStore,
    ) : IEventStore by inner {
        var rows = 0
        var returned = false

        override suspend fun rawQuery(
            filters: List<Filter>,
            onEach: (RawEvent) -> Unit,
        ) {
            inner.rawQuery(filters) {
                rows++
                onEach(it)
            }
            returned = true
        }
    }

    private fun event(n: Int) = Event(n.toString(16).padStart(64, '0'), "1".padStart(64, '0'), 1_000L + n, 1, emptyArray(), "note $n", "0".repeat(128))

    @Test
    fun aSessionClosedMidReplayStopsTheScan() =
        runTest {
            val store = CountingStore(EventStore(null))
            store.inner.batchInsert((1..500).map { event(it) })
            val server = NostrServer(store, { EmptyPolicy }, UnconfinedTestDispatcher(testScheduler))
            val frames = ArrayList<String>()
            var session: RelaySession? = null
            session =
                server.connect {
                    frames.add(it)
                    if (frames.size == 10) session!!.close()
                }
            session.receive("""["REQ","s",{"kinds":[1]}]""")

            assertEquals(10, frames.size)
            assertTrue(store.rows <= 11, "the store was read for ${store.rows} rows")

            // The reader is free and the relay goes on.
            val later = ArrayList<String>()
            server.connect { later.add(it) }.receive("""["REQ","t",{"kinds":[1],"limit":3}]""")
            assertEquals(4, later.size)
            assertTrue(store.returned)
            server.close()
        }
}
