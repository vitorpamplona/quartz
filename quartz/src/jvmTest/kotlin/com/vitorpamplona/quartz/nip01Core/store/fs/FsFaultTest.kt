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
package com.vitorpamplona.quartz.nip01Core.store.fs

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RejectionReason
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.name
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What senders, killed processes, disks and other stores do to a [FsEventStore]. */
class FsFaultTest {
    private lateinit var outer: Path
    private lateinit var root: Path
    private lateinit var store: FsEventStore

    @BeforeTest
    fun setup() {
        outer = Files.createTempDirectory("fs-fault-")
        root = outer.resolve("a/b/store")
        store = FsEventStore(root)
    }

    @AfterTest
    fun tearDown() {
        store.close()
        Files.walk(outer).use { it.sorted(Comparator.reverseOrder()).forEach { p -> Files.deleteIfExists(p) } }
    }

    private fun hex(i: Int) = i.toString(16).padStart(64, '0')

    private fun ev(
        id: Int,
        kind: Int = 1,
        createdAt: Long = id.toLong(),
        content: String = "",
        author: Int = 1,
        vararg tags: Array<String>,
    ): Event = EventFactory.create(hex(id), hex(author), createdAt, kind, arrayOf(*tags), content, "0".repeat(128))

    private suspend fun put(event: Event) = store.batchInsert(listOf(event)).single()

    private suspend fun found(filter: Filter) = store.query<Event>(filter).map { it.id }

    private fun reopen() {
        store.close()
        store = FsEventStore(root)
    }

    private fun eventFile(event: Event) = root.resolve("events/${event.id.take(2)}/${event.id.substring(2, 4)}/${event.id}.json")

    /** As a process killed right after it wrote [event]'s own file leaves it. */
    private fun plant(event: Event) {
        for (file in listOf(eventFile(event), root.resolve(".staging/${event.id}1.json"))) {
            Files.createDirectories(file.parent)
            Files.writeString(file, event.toJson())
        }
    }

    /** A kind 5's `e` and a tag's name were used as paths, and a relay wrote where a stranger told it to. */
    @Test
    fun nothingIsWrittenOutsideTheStore() =
        runBlocking {
            val victim = outer.resolve("a/victim${"v".repeat(45)}.json")
            Files.writeString(victim, ev(7).toJson())
            val before = Files.walk(outer).use { files -> files.filter { !it.startsWith(root) }.toList() }

            val relative = "../../../victim${"v".repeat(45)}".padEnd(64, 'v')
            put(ev(1, 5, 10, "", 1, arrayOf("e", "../../../../new/${"x".repeat(48)}"), arrayOf("e", relative), arrayOf("e", "$outer/abs/".padEnd(64, 'x'))))
            put(ev(2, 1, 10, "", 1, arrayOf("/", "$outer/tag".removePrefix("/")), arrayOf("/", "tmp"), arrayOf(".", "x"), arrayOf("\u0000", "x")))

            assertEquals(before, Files.walk(outer).use { files -> files.filter { !it.startsWith(root) }.toList() })
            assertTrue(!Path.of("/tmp/0000000010-${hex(2)}").exists())
            assertEquals(emptyList(), found(Filter(tags = mapOf("/" to listOf("tmp")))))
            assertEquals(emptyList(), found(Filter(ids = listOf("../../../victim", "\u0000", "a"))))
            assertEquals(emptyList(), found(Filter(authors = listOf("../../../victim"), kinds = listOf(0))))
        }

    @Test
    fun aLongRunOfCjkLettersIsStoredAndFound() =
        runBlocking {
            val word = "\u6F22".repeat(300)
            assertIs<IEventStore.InsertOutcome.Accepted>(put(ev(1, content = "$word apple")))
            assertEquals(listOf(hex(1)), found(Filter(search = word)))
            assertEquals(listOf(hex(1)), found(Filter(search = "\u6F22\u6F22*")))
        }

    @Test
    fun anyTimestampIsFoundInOrder() =
        runBlocking {
            val times = listOf(1_700_000_000_000L, -5L, 0L, 1_700_000_000L, 99_999_999_999L)
            times.forEachIndexed { i, at -> put(ev(i + 1, createdAt = at)) }
            assertEquals(times.sortedDescending(), store.query<Event>(Filter(kinds = listOf(1))).map { it.createdAt })
            assertEquals(listOf(99_999_999_999L, 1_700_000_000L), store.query<Event>(Filter(kinds = listOf(1), since = 1, until = 99_999_999_999L)).map { it.createdAt })
        }

    @Test
    fun aSearchWithIdsAppliesBoth() =
        runBlocking {
            store.batchInsert(listOf(ev(1, content = "apple"), ev(2, content = "pear"), ev(3, content = "apple")))
            val both = Filter(ids = listOf(hex(1), hex(2)), search = "apple")
            assertEquals(listOf(hex(1)), found(both))
            store.delete(both)
            assertEquals(listOf(hex(3), hex(2)), found(Filter()))
            store.delete(Filter(search = "  "))
            store.delete(listOf(Filter(search = " "), Filter(search = "language:en"), Filter(ids = listOf(hex(3)))))
            assertEquals(listOf(hex(2)), found(Filter()))
        }

    @Test
    fun aStrangersDeletionDoesNotReplaceTheAuthorsOwn() =
        runBlocking {
            val note = ev(1)
            put(note)
            put(ev(2, 5, 10, "", 2, arrayOf("e", note.id)))
            assertEquals(1, store.count(Filter(ids = listOf(note.id))))
            put(ev(3, 5, 11, "", 1, arrayOf("e", note.id)))
            assertEquals(RejectionReason.DELETED, assertIs<IEventStore.InsertOutcome.Rejected>(put(note)).reason)
            // As stores wrote them until now.
            Files.move(root.resolve("tombstones/id/${note.id}-${hex(1)}.json"), root.resolve("tombstones/id/${note.id}.json"))
            assertEquals(RejectionReason.DELETED, assertIs<IEventStore.InsertOutcome.Rejected>(put(note)).reason)
        }

    @Test
    fun whatAKilledInsertLeftIsFinishedAtTheNextOpen() =
        runBlocking {
            put(ev(1, 0, 1))
            put(ev(2, 1, 2, author = 2))
            put(ev(3, 1, 3, author = 3))
            plant(ev(11, 0, 11))
            plant(ev(12, 62, 12, "", 2, arrayOf("relay", "ALL_RELAYS")))
            plant(ev(13, 5, 13, "", 3, arrayOf("e", hex(3))))
            // Never committed: undone.
            Files.writeString(root.resolve(".staging/x.json"), ev(14).toJson())
            Files.writeString(root.resolve(".staging/y.json"), "")
            reopen()

            assertEquals(listOf(hex(11)), found(Filter(authors = listOf(hex(1)), kinds = listOf(0))))
            assertTrue(!eventFile(ev(1)).exists())
            assertTrue(!eventFile(ev(2)).exists())
            assertTrue(!eventFile(ev(3)).exists())
            assertEquals(0, store.count(Filter(ids = listOf(hex(14)))))
            assertEquals(0, Files.list(root.resolve(".staging")).use { it.count() })
        }

    /** The new profile was in place, and the old one not gone yet: two of them, for good. */
    @Test
    fun aReplacedVersionLeftBehindGoes() =
        runBlocking {
            val old = ev(1, 0, 1)
            put(ev(2, 0, 2))
            Files.createDirectories(eventFile(old).parent)
            Files.writeString(eventFile(old), old.toJson())
            Files.writeString(root.resolve(".staging/${old.id}.evicted"), old.toJson())
            reopen()
            assertTrue(!eventFile(old).exists())

            // A store an older version left so.
            Files.writeString(eventFile(old), old.toJson())
            store.scrub()
            assertEquals(listOf(hex(2)), found(Filter(kinds = listOf(0))))
            assertTrue(!eventFile(old).exists())
        }

    @Test
    fun aHalfWrittenSeedDoesNotKeepAnEmptyStoreShut() =
        runBlocking {
            Files.write(root.resolve(".seed"), ByteArray(3))
            reopen()
            assertEquals(8L, root.resolve(".seed").fileSize())
            put(ev(1))
            store.close()
            Files.write(root.resolve(".seed"), ByteArray(3))
            assertFailsWith<IllegalArgumentException> { FsEventStore(root) }
            Files.write(root.resolve(".seed"), ByteArray(8))
            reopen()
        }

    @Test
    fun aDamagedFileFailsNoQueryAndCanBeWrittenAgain() =
        runBlocking {
            for ((id, kind) in listOf(1 to 1, 2 to 0)) {
                put(ev(id, kind))
                Files.writeString(eventFile(ev(id)), "")
                assertEquals(emptyList(), found(Filter(kinds = listOf(kind))))
                assertIs<IEventStore.InsertOutcome.Accepted>(put(ev(id, kind)))
                assertEquals(listOf(hex(id)), found(Filter(kinds = listOf(kind), authors = listOf(hex(1)))))
                // Removed by hand.
                Files.delete(eventFile(ev(id)))
                assertIs<IEventStore.InsertOutcome.Accepted>(put(ev(id, kind)))
                assertEquals(listOf(hex(id)), found(Filter(kinds = listOf(kind))))
            }
        }

    /** A JVM is refused a file lock it already holds. Opening a store deleted what another one was writing. */
    @Test
    fun manyStoresShareAFolder() =
        runBlocking {
            launch(Dispatchers.IO) { repeat(50) { FsEventStore(root).close() } }
            repeat(4) { w ->
                launch(Dispatchers.IO) {
                    val mine = FsEventStore(root)
                    repeat(50) { i -> assertIs<IEventStore.InsertOutcome.Accepted>(mine.batchInsert(listOf(ev(1 + w * 100 + i))).single()) }
                    mine.close()
                }
            }
        }

    @Test
    fun queriesKeepTheirAnswersWhileTheIndexIsRebuilt() =
        runBlocking {
            store.batchInsert(List(300) { ev(it + 1, content = "apple") })
            val rebuild =
                launch(Dispatchers.IO) {
                    store.scrub()
                    store.reindexFullTextSearch()
                }
            var empty = 0
            while (rebuild.isActive) if (store.count(Filter(kinds = listOf(1), search = "apple", limit = 5)) == 0) empty++
            // Two renames: a query may still fall between them, not into the rebuild.
            assertTrue(empty <= 2, "$empty")
            assertEquals(300, store.count(Filter(search = "apple")))
            assertEquals(emptyList(), Files.list(root).use { files -> files.map { it.name }.filter { it.startsWith("idx.") }.toList() })
        }

    /** Killed between the two renames of a rebuild. */
    @Test
    fun aHalfSwappedIndexIsFinished() =
        runBlocking {
            put(ev(1, content = "apple"))
            store.close()
            Files.move(root.resolve("idx"), root.resolve("idx.new"))
            Files.createDirectory(root.resolve("idx.old"))
            reopen()
            assertEquals(1, store.count(Filter(search = "apple")))
        }

    @Test
    fun compactRemovesEmptyDirectories() =
        runBlocking {
            store.batchInsert(List(20) { ev(it + 1, 1, 1, "word$it", it + 1, arrayOf("t", "tag$it")) })
            store.delete(Filter(kinds = listOf(1)))
            store.compact()
            assertEquals(7, Files.walk(root.resolve("idx")).use { it.count() })
            put(ev(1))
            assertEquals(listOf(hex(1)), found(Filter(kinds = listOf(1))))
        }

    @Test
    fun aTransactionKeptPastItsEndIsRefused() =
        runBlocking {
            var kept: IEventStore.ITransaction? = null
            store.transaction { kept = this }
            assertFailsWith<IllegalStateException> { kept!!.insert(ev(1)) }
            assertEquals(0, store.count(Filter()))
        }
}
