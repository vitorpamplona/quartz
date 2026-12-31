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
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The write-ahead log stays bounded, whatever the readers do ([SQLiteConnectionPool.resetWalIfLarge]). */
class WalResetTest {
    private val sig = "0".repeat(128)
    private val dir = Files.createTempDirectory("wal-reset-").toFile()
    private val db = File(dir, "events.db").absolutePath
    private val wal = File("$db-wal")

    // Large rows: a few hundred of them outgrow the limit.
    private val content = "x".repeat(40_000)

    private fun batch(n: Int) =
        List(50) { i ->
            val id = (n * 50 + i).toString().padStart(64, '0')
            EventFactory.create<Event>(id, id, 1_000L + n, 1, emptyArray(), content, sig)
        }

    private val limit = 64L * 1024 * 1024

    // The size is looked at every 2,000 rows, 40 batches of 2.2 MB: a log just under the limit at one
    // look (SQLite started it over by itself a moment before) grows by that much until the next.
    private val bound = limit + 100L * 1024 * 1024

    @Test
    fun staysBoundedWhileReadersNeverPause() =
        runBlocking {
            val store = EventStore(dbName = db, indexStrategy = DefaultIndexingStrategy(indexFullTextSearch = false))
            store.store.pool.walResetBytes = limit
            try {
                store.batchInsert(batch(0))
                val done = AtomicBoolean(false)
                val readers =
                    List(4) {
                        async(Dispatchers.IO) {
                            while (!done.get()) store.query<Event>(Filter(kinds = listOf(1), limit = 50))
                        }
                    }
                var largest = 0L
                for (n in 1..150) {
                    store.batchInsert(batch(n))
                    largest = maxOf(largest, wal.length())
                }
                done.set(true)
                readers.awaitAll()
                // 300 MB went through it.
                assertTrue(largest < bound, "the log reached ${largest / 1_000_000} MB")
                assertEquals(151 * 50, store.count(Filter(kinds = listOf(1))))
            } finally {
                store.close()
                dir.deleteRecursively()
            }
        }

    /** A read that holds on (a slow subscriber) delays the reset, not the writes. */
    @Test
    fun aStuckReaderNeverBlocksWritesForLong() =
        runBlocking {
            val store = EventStore(dbName = db, indexStrategy = DefaultIndexingStrategy(indexFullTextSearch = false))
            store.store.pool.walResetBytes = limit
            try {
                store.batchInsert(batch(0))
                val reading = CountDownLatch(1)
                val release = CountDownLatch(1)
                val stuck =
                    async(Dispatchers.IO) {
                        var rows = 0
                        store.query<Event>(Filter(kinds = listOf(1))) {
                            if (rows++ == 0) {
                                reading.countDown()
                                release.await()
                            }
                        }
                        rows
                    }
                reading.await()
                var slowest = 0L
                for (n in 1..100) {
                    val t = System.nanoTime()
                    store.batchInsert(batch(n))
                    slowest = maxOf(slowest, (System.nanoTime() - t) / 1_000_000)
                }
                assertTrue(slowest < 3_000, "a write waited $slowest ms")
                assertTrue(wal.length() > limit, "the reader should have kept the log from starting over")
                release.countDown()
                assertEquals(50, stuck.await(), "the reader keeps its own snapshot")

                for (n in 101..200) store.batchInsert(batch(n))
                assertTrue(wal.length() < bound, "the log is still ${wal.length() / 1_000_000} MB")
            } finally {
                store.close()
                dir.deleteRecursively()
            }
        }
}
