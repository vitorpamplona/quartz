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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A batch indexes its text once, at its end: only the rows it leaves in the store may be found. */
class BatchSearchIndexTest {
    private val author = "a".repeat(64)

    private fun event(
        n: Int,
        kind: Int,
        content: String,
        vararg tags: Array<String>,
    ): Event = EventFactory.create(n.toString().padStart(64, '0'), author, 1_000L + n, kind, arrayOf(*tags), content, "0".repeat(128))

    @Test
    fun rowsDisplacedOrDeletedWithinTheirBatchAreNotIndexed() =
        runTest {
            val store = EventStore(dbName = null)
            val gone = event(3, 1, "zebra deleted")
            val outcomes =
                store.batchInsert(
                    listOf(
                        event(1, 30023, "zebra draft", arrayOf("d", "x")),
                        event(2, 30023, "zebra final", arrayOf("d", "x")),
                        gone,
                        event(4, 5, "", arrayOf("e", gone.id)),
                        event(5, 1, "zebra kept"),
                        event(5, 1, "zebra kept"),
                        event(6, 1, "zebra too"),
                    ),
                )
            assertEquals(6, outcomes.count { it == IEventStore.InsertOutcome.Accepted })

            val found = store.query<Event>(Filter(search = "zebra")).map { it.content }.toSet()
            assertEquals(setOf("zebra final", "zebra kept", "zebra too"), found)
            // No entry is left behind for a row that is gone.
            val indexed =
                store.store.pool.useReader { db ->
                    db.prepare("SELECT count(*) FROM event_fts WHERE event_fts MATCH 'zebra'").use {
                        it.step()
                        it.getInt(0)
                    }
                }
            assertEquals(3, indexed)
            store.close()
        }

    private class Unreadable(
        id: String,
        pubKey: String,
    ) : Event(id, pubKey, 5, 1, emptyArray(), "", "0".repeat(128)),
        SearchableEvent {
        override fun indexableContent(): String = throw IllegalStateException("unreadable")
    }

    @Test
    fun anEventWhoseTextCannotBeReadFailsAlone() =
        runTest {
            val store = EventStore(dbName = null)
            val outcomes = store.batchInsert(listOf(event(1, 1, "zebra one"), Unreadable("f".repeat(64), author), event(2, 1, "zebra two")))
            assertEquals(listOf(true, false, true), outcomes.map { it == IEventStore.InsertOutcome.Accepted })
            assertEquals(setOf("zebra one", "zebra two"), store.query<Event>(Filter(search = "zebra")).map { it.content }.toSet())
            store.close()
        }

    @Test
    fun aTransactionIndexesWhatItLeavesInTheStore() =
        runTest {
            val store = EventStore(dbName = null)
            val total = 2_500
            store.transaction {
                for (n in 10 until 10 + total) insert(event(n, 1, "zebra $n"))
                insert(event(9_000, 5, "", arrayOf("e", event(10, 1, "").id), arrayOf("e", event(9 + total, 1, "").id)))
            }
            assertEquals(total - 2, store.count(Filter(search = "zebra")))
            store.close()
        }
}
