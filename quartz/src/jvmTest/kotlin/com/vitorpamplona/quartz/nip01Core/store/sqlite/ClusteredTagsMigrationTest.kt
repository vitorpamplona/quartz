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

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RejectionReason
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The v7 → v8 upgrade: `event_tags` becomes one table clustered by event, holding a repeated tag once. */
class ClusteredTagsMigrationTest {
    private lateinit var dbFile: Path

    private fun path() = dbFile.toAbsolutePath().toString()

    @BeforeTest
    fun setup() {
        dbFile = Files.createTempFile("clustered-tags-migration-", ".db")
        Files.deleteIfExists(dbFile)
    }

    @AfterTest
    fun tearDown() {
        listOf("", "-wal", "-shm", "-journal").forEach { Path.of(dbFile.toString() + it).deleteIfExists() }
    }

    private val sig = "0".repeat(128)

    private fun hex(i: Int) = i.toString().padStart(64, '0')

    private fun ev(
        id: Int,
        pubkey: Int,
        createdAt: Long,
        kind: Int,
        vararg tags: Array<String>,
    ): Event = EventFactory.create(hex(id), hex(pubkey), createdAt, kind, arrayOf(*tags), "text $id", sig)

    private val note = ev(1, 100, 10, 1, arrayOf("p", hex(200)), arrayOf("p", hex(200)), arrayOf("t", "a"))
    private val reactions = List(50) { ev(1000 + it, 300 + it, 20L + it, 7, arrayOf("e", hex(1)), arrayOf("p", hex(100))) }
    private val deleted = ev(2, 100, 11, 1)
    private val deletion = ev(3, 100, 30, 5, arrayOf("e", hex(2)))

    /** Puts back what v7 had: a rowid table, its own index on the event, a row per repeated tag. */
    private fun downgradeToV7(strategy: IndexingStrategy) {
        BundledSQLiteDriver().open(path()).use { db ->
            val trigger =
                db.prepare("SELECT sql FROM sqlite_master WHERE name = 'reject_deleted_events'").use {
                    it.step()
                    it.getText(0)
                }
            db.exec("DROP TRIGGER reject_deleted_events")
            db.exec("ALTER TABLE event_tags RENAME TO clustered")
            db.exec(
                """
                CREATE TABLE event_tags (
                    event_header_row_id INTEGER NOT NULL, tag_hash INTEGER NOT NULL, created_at INTEGER NOT NULL,
                    kind INTEGER NOT NULL, pubkey_hash INTEGER NOT NULL,
                    FOREIGN KEY (event_header_row_id) REFERENCES event_headers(row_id) ON DELETE CASCADE
                )
                """,
            )
            db.exec("INSERT INTO event_tags SELECT event_header_row_id, tag_hash, created_at, kind, pubkey_hash FROM clustered")
            db.exec("INSERT INTO event_tags SELECT event_header_row_id, tag_hash, created_at, kind, pubkey_hash FROM clustered WHERE event_header_row_id = 1")
            // A tag whose event is gone, as a tool deleting with foreign keys off leaves behind.
            db.exec("INSERT INTO event_tags VALUES (999999, 1, 1, 1, 1)")
            db.exec("DROP TABLE clustered")
            db.exec("CREATE INDEX fk_event_tags_header_id ON event_tags (event_header_row_id)")
            db.exec("CREATE INDEX query_by_tags_hash_kind ON event_tags (tag_hash, kind, created_at DESC)")
            if (strategy.indexTagsWithKindAndPubkey) {
                db.exec("CREATE INDEX query_by_tags_hash_kind_pubkey ON event_tags (tag_hash, kind, pubkey_hash, created_at DESC)")
            }
            db.exec("CREATE TRIGGER event_tags_prevent_update BEFORE UPDATE ON event_tags FOR EACH ROW BEGIN SELECT RAISE(ABORT, 'no'); END")
            db.exec(trigger)
            db.exec("PRAGMA user_version = 7")
        }
    }

    private suspend fun assertServes(store: EventStore) {
        assertEquals(listOf(note.id), store.query<Event>(Filter(tags = mapOf("p" to listOf(hex(200))))).map { it.id })
        assertEquals(1, store.count(Filter(tags = mapOf("p" to listOf(hex(200))))))
        assertEquals(
            reactions.reversed().take(10).map { it.id },
            store.query<Event>(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1))), limit = 10)).map { it.id },
        )
        assertEquals(50, store.count(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1))))))
        assertEquals(50, store.count(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1)), "p" to listOf(hex(100))))))
    }

    @Test
    fun upgradeKeepsEveryTagAndEveryRule() =
        runBlocking {
            for (big in listOf(false, true)) {
                for (strategy in listOf(DefaultIndexingStrategy(), DefaultIndexingStrategy(indexTagsWithKindAndPubkey = true))) {
                    tearDown()
                    EventStore(dbName = path(), indexStrategy = strategy).also {
                        it.batchInsert(listOf(note) + reactions + deletion)
                        assertServes(it)
                        it.close()
                    }
                    downgradeToV7(strategy)

                    val store = EventStore(dbName = path(), indexStrategy = strategy)
                    if (big) store.store.eventIndexModule.maxTagsToSort = 0
                    try {
                        assertServes(store)
                        assertTrue("COVERING INDEX" in store.store.planQuery(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1))), limit = 10)))

                        // NIP-09 blocking reads event_tags from a trigger the migration had to rebuild.
                        val blocked = assertIs<IEventStore.InsertOutcome.Rejected>(store.batchInsert(listOf(deleted)).single())
                        assertTrue("deletion" in blocked.reason, blocked.reason)

                        // The cascade still finds an event's tags, and new events still get theirs.
                        store.delete(Filter(ids = listOf(hex(1000))))
                        assertEquals(49, store.count(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1))))))
                        val again = ev(4, 100, 40, 1, arrayOf("t", "b"), arrayOf("t", "b"), arrayOf("t", "c"))
                        assertIs<IEventStore.InsertOutcome.Accepted>(store.batchInsert(listOf(again)).single())
                        assertEquals(RejectionReason.DUPLICATE, assertIs<IEventStore.InsertOutcome.Rejected>(store.batchInsert(listOf(again)).single()).reason)
                        assertEquals(listOf(again.id), store.query<Event>(Filter(tags = mapOf("t" to listOf("b")))).map { it.id })
                    } finally {
                        store.close()
                    }
                    // A second open has nothing left to upgrade.
                    EventStore(dbName = path(), indexStrategy = strategy).also {
                        assertEquals(49, it.count(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(hex(1))))))
                        it.close()
                    }
                }
            }
        }

    private fun SQLiteConnection.exec(sql: String) = prepare(sql).use { it.step() }

    /** The index an operator added and what ANALYZE learned outlive the table they were on. */
    @Test
    fun upgradeKeepsIndexesAndStatistics() =
        runBlocking {
            EventStore(path()).run {
                insert(ev(10, 100, 20, 1, arrayOf("t", "x")))
                close()
            }
            downgradeToV7(DefaultIndexingStrategy())
            BundledSQLiteDriver().open(path()).use { db ->
                db.exec("CREATE INDEX my_tags ON event_tags (created_at)")
                // None of these may keep the store from opening.
                db.exec("CREATE VIEW my_view AS SELECT tag_hash FROM event_tags")
                db.exec("CREATE TABLE gone (x)")
                db.exec("CREATE VIEW broken AS SELECT x FROM gone")
                db.exec("DROP TABLE gone")
                db.exec("CREATE TRIGGER my_trigger AFTER INSERT ON event_tags BEGIN SELECT 1; END")
                db.exec("ANALYZE")
            }
            EventStore(path()).run {
                assertEquals(1, count(Filter(tags = mapOf("t" to listOf("x")))))
                close()
            }
            BundledSQLiteDriver().open(path()).use { db ->
                fun count(sql: String) =
                    db.prepare(sql).use {
                        it.step()
                        it.getInt(0)
                    }
                assertEquals(2, count("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('my_tags', 'my_trigger')"))
                assertTrue(count("SELECT COUNT(*) FROM my_view") > 0)
                assertTrue(count("SELECT COUNT(*) FROM sqlite_stat1 WHERE tbl = 'event_tags'") > 0)
            }
        }

    /** Before v8 a kind Quartz has no class for was stored without its address: every version was kept, and none deleted by it. */
    @Test
    fun kindsWithoutAClassGetTheirAddress() =
        runBlocking {
            val kept = ev(10, 100, 20, 39_997, arrayOf("d", "x"))
            val tie = ev(11, 100, 20, 39_997, arrayOf("d", "x"))
            val older = ev(12, 100, 15, 39_997, arrayOf("d", "x"))
            val other = ev(13, 100, 15, 39_997, arrayOf("d", "y"))
            val gone = ev(14, 100, 15, 10_500)
            val newer = ev(15, 101, 40, 10_500)
            val deletions = listOf(ev(16, 100, 30, 5, arrayOf("a", "10500:${hex(100)}:")), ev(17, 101, 30, 5, arrayOf("a", "10500:${hex(101)}:")))
            // Stored as other kinds, then given the kind and no address, as v7 had them.
            val before = listOf(older, tie, kept, other, gone, newer)
            EventStore(path()).run {
                batchInsert(before.map { Event(it.id, it.pubKey, it.createdAt, 1, it.tags, it.content, it.sig) } + deletions)
                close()
            }
            BundledSQLiteDriver().open(path()).use { db ->
                val guard =
                    db.prepare("SELECT sql FROM sqlite_master WHERE name = 'event_headers_prevent_update'").use {
                        it.step()
                        it.getText(0)
                    }
                db.exec("DROP TRIGGER event_headers_prevent_update")
                before.forEach { db.exec("UPDATE event_headers SET kind = ${it.kind} WHERE id = '${it.id}'") }
                db.exec(guard)
            }
            downgradeToV7(DefaultIndexingStrategy())

            val store = EventStore(path())
            assertEquals(listOf(newer.id, kept.id, other.id), store.query<Event>(Filter(kinds = listOf(10_500, 39_997))).map { it.id })
            assertEquals(listOf(kept.id), store.query<Event>(Filter(kinds = listOf(39_997), tags = mapOf("d" to listOf("x")))).map { it.id })
            assertIs<IEventStore.InsertOutcome.Rejected>(store.batchInsert(listOf(older)).single())
            store.insert(ev(18, 100, 50, 5, arrayOf("a", "39997:${hex(100)}:x")))
            assertEquals(listOf(other.id), store.query<Event>(Filter(kinds = listOf(39_997))).map { it.id })
            store.close()
        }
}
