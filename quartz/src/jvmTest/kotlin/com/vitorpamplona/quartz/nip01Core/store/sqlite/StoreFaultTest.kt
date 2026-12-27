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

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What the store does when something goes wrong around it: cancelled readers, a full disk, a killed process, a second process. */
class StoreFaultTest {
    private val dir = Files.createTempDirectory("store-fault-").toFile()

    private fun path(name: String = "a.db") = File(dir, name).absolutePath

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private suspend fun EventStore.one(sql: String) = store.pool.useWriter { db -> db.prepare(sql).use { if (it.step()) it.getText(0) else null } }

    private suspend fun assertSound(store: EventStore) {
        assertEquals("ok", store.one("PRAGMA integrity_check"))
        assertEquals("0", store.one("SELECT count(*) FROM pragma_foreign_key_check"))
        assertEquals("0", store.one("SELECT count(*) FROM event_headers WHERE json_array_length(tags) > 0 AND row_id NOT IN (SELECT event_header_row_id FROM event_tags)"))
        assertEquals(store.count(Filter()), store.count(Filter(search = "needle")), "every event is found by its text")
    }

    /** A relay cancels a REQ whenever its client closes it, also in the instant a connection is handed to it. */
    @Test
    fun aCancelledReadGivesItsConnectionBack() =
        runBlocking {
            val pool = SQLiteConnectionPool(BundledSQLiteDriver(), path(), numReaders = 1)
            val taken = CountDownLatch(1)
            val release = CountDownLatch(1)
            val holder =
                thread {
                    runBlocking {
                        pool.useReader {
                            taken.countDown()
                            release.await()
                        }
                    }
                }
            taken.await()
            val waiting = launch(start = CoroutineStart.UNDISPATCHED) { pool.useReader { } }
            // The connection is handed to the waiting read, which can't run before it is cancelled: this thread is its dispatcher.
            release.countDown()
            holder.join()
            waiting.cancelAndJoin()

            assertNotNull(withTimeoutOrNull(5_000) { pool.useReader { } }, "no connection left to read with")
            pool.close()
        }

    /** Four clients that asked for everything and left held every reader until the last row. */
    @Test
    fun aCancelledReadStopsReading() =
        runBlocking {
            for (file in listOf(path(), null)) {
                val store = EventStore(file)
                store.batchInsert(List(1_000) { note(it, 0) })
                var rows = 0
                launch {
                    store.query<Event>(Filter()) {
                        rows++
                        cancel()
                    }
                }.join()
                assertTrue(rows in 1..64, "read $rows rows after it was cancelled")
                assertEquals(1_000, store.query<Event>(Filter()).size)
                store.close()
            }
        }

    /** Whatever the statement the disk fills up under, an event reported stored is stored. */
    @Test
    fun aFullDiskNeverLosesAnAcceptedEvent() =
        runBlocking {
            val problems = ArrayList<String>()
            for (room in 0..60) {
                val store = EventStore(path("full-$room.db"), indexStrategy = DefaultIndexingStrategy(maintainLiveNegentropyIndex = true))
                store.batchInsert(List(20) { note(it, 0) })
                store.liveNegentropySnapshot(1_000)
                val pages = store.one("PRAGMA page_count")!!.toLong()
                store.one("PRAGMA max_page_count = ${pages + room}")
                val batch = List(40) { note(1_000 + it, 1, size = if (it % 7 == 3) 9_000 else 300) }
                val accepted =
                    runCatching { store.batchInsert(batch) }.fold(
                        { outcomes -> batch.filterIndexed { i, _ -> outcomes[i] is IEventStore.InsertOutcome.Accepted }.map { it.id } },
                        { emptyList() },
                    )
                val stored = store.query<Event>(Filter(authors = listOf(hex(1)))).map { it.id }
                if (accepted.sorted() != stored.sorted()) problems += "room $room: ${accepted.size} accepted, ${stored.size} stored"
                store.one("PRAGMA max_page_count = 1000000")
                if (store.liveNegentropySnapshot(1_000)!!.size() != store.count(Filter())) problems += "room $room: live index"
                if (store.batchInsert(listOf(note(5_000, 2))) != listOf(IEventStore.InsertOutcome.Accepted)) problems += "room $room: not writable afterwards"
                assertSound(store)
                store.close()
            }
            assertEquals(emptyList(), problems)
        }

    /** A caller that carries on after a failed insert must not end up outside the transaction, each insert on its own. */
    @Test
    fun aTransactionThatHitAFullDiskIsAllOrNothing() =
        runBlocking {
            val problems = ArrayList<String>()
            for (room in 0..40) {
                val store = EventStore(path("tx-$room.db"))
                store.batchInsert(List(20) { note(it, 0) })
                val pages = store.one("PRAGMA page_count")!!.toLong()
                store.one("PRAGMA max_page_count = ${pages + room}")
                val batch = List(40) { note(1_000 + it, 1, size = if (it % 7 == 3) 9_000 else 300) }
                val inserted = ArrayList<String>()
                val committed = runCatching { store.transaction { batch.forEach { e -> if (runCatching { insert(e) }.isSuccess) inserted += e.id } } }.isSuccess
                val stored = store.query<Event>(Filter(authors = listOf(hex(1)))).map { it.id }
                if (stored.sorted() != (if (committed) inserted.sorted() else emptyList())) problems += "room $room: committed=$committed, ${inserted.size} inserted, ${stored.size} stored"
                store.one("PRAGMA max_page_count = 1000000")
                assertSound(store)
                store.close()
            }
            assertEquals(emptyList(), problems)
        }

    @Test
    fun aKilledProcessLosesNothingItReported() {
        repeat(6) { round ->
            val db = path("kill-$round.db")
            val child = child("write", db, "$round")
            val reported = ArrayList<String>()
            val reader =
                Thread {
                    val _ = runCatching { child.inputStream.bufferedReader().forEachLine { if (it.startsWith("OK ")) reported.addAll(it.substring(3).split(',')) } }
                }.apply { start() }
            while (reported.size < 200 && child.isAlive) Thread.sleep(5)
            Thread.sleep(Random(round).nextLong(5, 150))
            child.destroyForcibly().waitFor()
            reader.join()
            assertTrue(reported.size >= 200, "the child wrote ${reported.size}")
            runBlocking {
                val store = EventStore(db)
                val stored = store.query<Event>(Filter()).mapTo(HashSet()) { it.id }
                // The last line may have been cut by the kill.
                assertEquals(emptyList(), reported.filter { it.length == 64 && it !in stored })
                assertSound(store)
                store.close()
            }
        }
    }

    /** `amy` run twice at once on the same file, new or not. */
    @Test
    fun twoProcessesShareAFile() {
        repeat(3) { round ->
            val db = path("two-$round.db")
            val children = List(3) { child("some", db, "${round * 10 + it}") }
            val out = children.map { it.inputStream.bufferedReader().readText() }
            children.forEach { assertTrue(it.waitFor(60, TimeUnit.SECONDS)) }
            assertEquals(
                List(3) { 0 },
                children.map { it.exitValue() },
                out.joinToString("\n") {
                    it
                        .lines()
                        .dropWhile { l -> !l.startsWith("Exception") }
                        .take(12)
                        .joinToString("\n")
                },
            )
            runBlocking {
                val store = EventStore(db)
                assertEquals(3 * 300, store.count(Filter()))
                assertSound(store)
                store.close()
            }
        }
    }

    @Test
    fun closingUnderLoadEndsEveryCaller() =
        runBlocking {
            repeat(30) { round ->
                val store = EventStore(path("close-$round.db"))
                store.batchInsert(List(200) { note(it, 0) })
                withContext(Dispatchers.Default) {
                    val load =
                        List(12) { n ->
                            launch {
                                val _ =
                                    runCatching {
                                        var i = 0
                                        while (true) {
                                            if (n % 4 == 0) store.batchInsert(listOf(note(10_000 * (n + 1) + i++, 1))) else store.query<Event>(Filter(kinds = listOf(1), limit = 50))
                                            yield()
                                        }
                                    }
                            }
                        }
                    delay(Random(round).nextLong(1, 20))
                    withTimeout(20_000) {
                        launch(Dispatchers.IO) { store.close() }.join()
                        load.forEach { it.join() }
                    }
                }
            }
        }

    private fun child(vararg args: String): Process =
        ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Xmx256m", "-cp", System.getProperty("java.class.path"), "com.vitorpamplona.quartz.nip01Core.store.sqlite.StoreFaultChild", *args)
            .redirectErrorStream(true)
            .start()

    internal companion object {
        private val sig = "0".repeat(128)

        fun hex(i: Int) = i.toString().padStart(64, '0')

        fun note(
            id: Int,
            author: Int,
            size: Int = 10,
        ): Event = EventFactory.create(hex(id), hex(author), 1_000L + id, 1, arrayOf(arrayOf("t", "tag$id"), arrayOf("p", hex(id))), "needle " + "x".repeat(size), sig)
    }
}

/** The process [StoreFaultTest] kills: `write` until then, or `some` events. Prints the ids it was told are stored. */
internal object StoreFaultChild {
    @JvmStatic
    fun main(args: Array<String>) =
        runBlocking {
            val store = EventStore(args[1])
            var next = args[2].toInt() * 1_000_000
            var batches = if (args[0] == "some") 30 else Int.MAX_VALUE
            while (batches-- > 0) {
                val batch = List(10) { StoreFaultTest.note(next++, 1) }
                val outcomes = store.batchInsert(batch)
                check(outcomes.all { it is IEventStore.InsertOutcome.Accepted }) { outcomes.toString() }
                println("OK " + batch.joinToString(",") { it.id })
            }
            store.close()
        }
}
