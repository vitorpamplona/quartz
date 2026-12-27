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

import com.vitorpamplona.quartz.nip01Core.cache.projection.EventStoreProjection
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.IngestQueue
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip01Core.store.ObservableEventStore
import com.vitorpamplona.quartz.nip77Negentropy.LiveNegentropyIndex
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What happens around the store's reads and writes: closing, sweeping, announcing and queueing. */
class StoreConcurrencyTest {
    private val folder = Files.createTempDirectory("store-concurrency").toFile()

    @AfterTest
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun path(name: String = "s.db") = folder.resolve(name).path

    private fun hex(i: Int) = i.toString(16).padStart(64, '0')

    private fun ev(
        id: Int,
        kind: Int = 1,
        createdAt: Long = id.toLong(),
        content: String = "",
        vararg tags: Array<String>,
    ): Event = EventFactory.create(hex(id), hex(1), createdAt, kind, arrayOf(*tags), content, "0".repeat(128))

    /** The connection was handed to a write that only this thread could run, and this thread waited for it. */
    @Test(timeout = 20_000)
    fun closingDoesNotWaitForWritesOnItsOwnThread() {
        for (file in listOf(path(), null)) {
            runBlocking {
                val store = EventStore(file)
                store.insert(ev(1))
                val holds = CountDownLatch(1)
                val release = CountDownLatch(1)
                val holder =
                    thread {
                        runBlocking {
                            store.store.pool.useWriter {
                                holds.countDown()
                                release.await()
                            }
                        }
                    }
                holds.await()
                var failure: Throwable? = null
                val waiting = launch(start = CoroutineStart.UNDISPATCHED) { failure = runCatching { store.insert(ev(2)) }.exceptionOrNull() }
                release.countDown()
                holder.join()
                store.close()
                waiting.join()
                assertIs<IllegalStateException>(failure)
            }
        }
    }

    @Test
    fun aTransactionKeptPastItsEndIsRefused() =
        runBlocking {
            val store = EventStore(path())
            var kept: IEventStore.ITransaction? = null
            store.transaction { kept = this }
            assertFailsWith<IllegalStateException> { kept!!.insert(ev(1)) }
            assertEquals(0, store.count(Filter()))
            store.close()
        }

    @Test
    fun aSweepOfManyBatchesTakesThemAll() =
        runBlocking {
            val store = EventStore(path())
            val soon = TimeUtils.now() + 2
            store.batchInsert(List(2_500) { ev(it + 1, 1, 1, "", arrayOf("expiration", "$soon")) } + ev(5_000))
            delay(4_000)
            store.deleteExpiredEvents()
            assertEquals(1, store.count(Filter()))
            store.close()
        }

    /** A deferred store's catch-up indexed again what a reindex had just indexed. */
    @Test
    fun aReindexIsNotRepeatedByTheCatchUp() =
        runBlocking {
            for (batched in listOf(false, true)) {
                val store = EventStore(path("fts-$batched.db"), indexStrategy = DefaultIndexingStrategy(deferFullTextSearchIndexing = true))
                store.batchInsert(List(50) { ev(it + 1, content = "apple $it") })

                suspend fun watermark() =
                    store.store.pool.useReader { db ->
                        db.prepare("SELECT last_row_id FROM fts_catchup_state").use {
                            it.step()
                            it.getLong(0)
                        }
                    }
                assertEquals(0L, watermark())
                if (batched) {
                    var cursor: String? = null
                    do {
                        val step = store.store.reindexFullTextSearch(cursor, 20)
                        cursor = step.cursor
                    } while (!step.done)
                } else {
                    store.store.reindexFullTextSearch()
                }
                assertEquals(50L, watermark())
                assertEquals(50, store.count(Filter(search = "apple")))
                store.close()
            }
        }

    @Test
    fun aSnapshotNeverSeesHalfAWrite() {
        val index = LiveNegentropyIndex()
        val versions = List(2) { v -> List(200) { ev(1 + it + v * 200) }.map { IdAndTime(it.createdAt, it.id) } }
        index.rebuild(versions[0])
        val done = AtomicBoolean()
        val writer =
            thread {
                repeat(5_000) { index.apply(versions[it % 2], versions[(it + 1) % 2]) }
                done.set(true)
            }
        while (!done.get()) assertEquals(200, index.sealedSnapshot(Int.MAX_VALUE)!!.size())
        writer.join()
    }

    /** Events dated in the future put every normal one far from the end, and each dropped the index. */
    @Test
    fun aFewFarInsertsKeepTheIndexAndABackfillDropsIt() {
        val index = LiveNegentropyIndex()
        index.rebuild(List(50_000) { IdAndTime(10_000L + it, hex(it + 1)) })
        repeat(100) { index.insert(IdAndTime(1L + it, hex(100_000 + it))) }
        assertTrue(index.isPopulated())
        repeat(1_000) { index.insert(IdAndTime(1_000L + it, hex(200_000 + it))) }
        assertTrue(!index.isPopulated())
    }

    /** One bad event, or a store with a timeout of its own, and no publish was ever answered again. */
    @Test
    fun theQueueOutlivesAFailure() =
        runBlocking {
            val inner = EventStore(null)
            val store =
                object : IEventStore by inner {
                    override suspend fun batchInsert(events: List<Event>): List<IEventStore.InsertOutcome> {
                        if (events.any { it.content == "slow" }) withTimeout(10) { delay(5_000) }
                        return inner.batchInsert(events)
                    }
                }
            val queue =
                IngestQueue(
                    store,
                    Dispatchers.Default,
                    verify = { if (it.content == "bad") error("hook") else true },
                    onBatchCommitted = { error("commit hook") },
                )

            suspend fun publish(event: Event): IEventStore.InsertOutcome {
                val outcome = CompletableDeferred<IEventStore.InsertOutcome>()
                queue.submit(event, false) { outcome.complete(it) }
                return withTimeout(5_000) { outcome.await() }
            }
            assertIs<IEventStore.InsertOutcome.Rejected>(publish(ev(1, content = "bad")))
            assertIs<IEventStore.InsertOutcome.Failed>(publish(ev(2, content = "slow")))
            assertIs<IEventStore.InsertOutcome.Accepted>(publish(ev(3)))
            queue.close()
            inner.close()
        }

    private suspend fun ObservableEventStore.agreesWithAProjection(writes: suspend () -> Unit) {
        val projection = EventStoreProjection<Event>(this, listOf(Filter()))
        val end = ev(999_999, 20_001)
        withContext(Dispatchers.Default) {
            val ready = CompletableDeferred<Unit>()
            val collector =
                launch {
                    changes
                        .onSubscription {
                            projection.seed()
                            ready.complete(Unit)
                        }.collect {
                            if (it is ObservableEventStore.StoreChange.Insert && it.event.id == end.id) throw CancellationException("end")
                            projection.apply(it)
                        }
                }
            ready.await()
            writes()
            insert(end)
            collector.join()
        }
        assertEquals(
            query<Event>(Filter()).map { it.id }.toSet(),
            projection
                .snapshot()
                .items
                .map { it.value.id }
                .toSet(),
        )
    }

    @Test
    fun changesAreAnnouncedInTheOrderTheyWereMade() =
        runBlocking {
            val store = ObservableEventStore(EventStore(path()))
            store.agreesWithAProjection {
                withContext(Dispatchers.Default) {
                    repeat(16) { c ->
                        launch {
                            repeat(100) { i ->
                                val e = ev(1 + c * 1_000 + i)
                                val insert = launch { store.batchInsert(List(5) { ev(e.createdAt.toInt() + 100_000 * (it + 1)) } + e) }
                                while (store.count(Filter(ids = listOf(e.id))) == 0) delay(1)
                                store.delete(Filter(ids = listOf(e.id)))
                                // Stored, so announced, even when cancelled.
                                insert.cancel()
                            }
                        }
                    }
                }
            }
            store.close()
        }

    @Test
    fun aProjectionDropsWhatTheStoreDrops() =
        runBlocking {
            val store = ObservableEventStore(EventStore(null))
            val old = ev(1)
            // Older than its target: it deletes on arrival only (STORE-D04), and the seed must not repeat it.
            store.insert(ev(2, 5, 0, "", arrayOf("e", old.id)))
            store.insert(old)
            store.agreesWithAProjection {
                store.batchInsert(List(5) { ev(10 + it, content = if (it == 0) "apple" else "pear") })
                store.delete(Filter())
                store.delete(listOf(Filter(search = " "), Filter(search = "language:en")))
                store.delete(Filter(search = "apple"))
                store.delete(Filter(kinds = listOf(1), limit = 1))
                store.insert(ev(20, 5, 50, "", arrayOf("e", hex(2))))
                store.insert(ev(21, 39_997, 60, "", arrayOf("d", "x")))
                store.insert(ev(22, 39_997, 61, "", arrayOf("d", "x")))
            }
            assertEquals(4 + 2 + 1, store.count(Filter()))
            store.close()
        }
}
