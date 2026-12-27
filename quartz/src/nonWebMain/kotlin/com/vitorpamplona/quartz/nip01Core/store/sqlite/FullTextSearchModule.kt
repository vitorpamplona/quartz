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
import androidx.sqlite.SQLiteException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.store.FtsReindexProgress
import com.vitorpamplona.quartz.nip50Search.SearchQuery
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.EventFactory

/**
 * NIP-50 full-text search index over event content.
 *
 * The index is a **contentless** FTS5 table (`content=''`,
 * `contentless_delete=1`) whose `rowid` is the event's
 * `event_headers.row_id`. Two consequences:
 *
 *  - **Deletes.** The `fts_foreign_key` trigger deletes by `rowid` (an FTS5
 *    primary-key seek, O(log n)). The old `fts5(event_header_row_id,
 *    content)` schema deleted by a *regular* column, which FTS5 cannot seek —
 *    it scans the whole index per delete (O(n)), so deletion throughput
 *    degraded with corpus size. Every event removal fires this trigger
 *    (replaceable rotation, kind-5, expiration, right-to-vanish), so the
 *    seek matters. Measured `Fts5CapabilityProbe`/`FtsSearchScalingBenchmark`:
 *    ~78× at 8k rows and widening with the table.
 *  - **Size.** A contentless table stores only the inverted index, not a
 *    second copy of the tokenized text. The indexed text is *derived*
 *    ([SearchableEvent.indexableContent], not any raw column), so FTS5
 *    external-content — which reads the source column from the base table —
 *    cannot express it; contentless is the correct primitive.
 *
 * Search results are ordered by **relevance**, per NIP-50 ("descending order
 * by quality of search result ... not by the usual `.created_at`", limit
 * applied after the score) — via FTS5 bm25 (`ORDER BY event_fts.rank`), with
 * `created_at DESC` only as a tie-break. This holds for *every* search filter:
 * the tag-free shape ([QueryBuilder.makeSimpleSearch]), `search + tag` (whose
 * row-id subquery carries the rank through via `projectRank`), and a
 * multi-filter all-search REQ (unioned, deduped by event keeping the best
 * score). Only the negentropy snapshot — and a multi-filter REQ mixing search
 * and non-search branches — keep `created_at` (a sync set / a branch with no
 * defined relevance). bm25 must score every match, so search latency still grows with the
 * match set regardless of ordering; corpus-independent search needs an
 * external engine, not this index.
 *
 * When [enabled] is `false` the module becomes an inert no-op: no
 * `event_fts` virtual table and no `fts_foreign_key` delete trigger are
 * created, inserts skip the per-event tokenization cost, and the reindex
 * entry points do nothing. This is for deployments that never query the
 * SQLite store for search — e.g. a relay that offloads NIP-50 to an
 * external engine such as Vespa — and don't want to pay the write-time
 * FTS indexing (or the per-delete trigger) overhead. Search filters are
 * handled by [QueryBuilder], which returns no matches when search is off.
 */
class FullTextSearchModule(
    val enabled: Boolean = true,
    /**
     * Skip tokenization in [insert] and let [catchUpBatch] index from the
     * persisted watermark instead. See
     * [IndexingStrategy.deferFullTextSearchIndexing] for the contract —
     * something must drive the catch-up (the relay server does).
     */
    val deferIndexing: Boolean = false,
) : IModule {
    val tableName = "event_fts"
    val triggerName = "fts_foreign_key"

    /**
     * The FTS column that links back to `event_headers`. It is the implicit
     * `rowid` of the (contentless) FTS table, which we set equal to
     * `event_headers.row_id` on every insert — so the join is
     * `event_headers.row_id = event_fts.rowid`, with no stored column.
     */
    val rowIdColumn = "rowid"
    val contentName = "content"
    val stateTableName = "fts_catchup_state"

    /**
     * Whether the on-disk `event_fts` is an FTS5 table (vs the fts4/fts3
     * fallback). Only FTS5 supports the contentless schema and the
     * `merge`/`optimize` maintenance commands; the fallback stores content
     * and skips maintenance. Read only on the (single-threaded) writer.
     * Cached lazily from `sqlite_master` so a reopened DB — where [create]
     * never runs — still resolves it.
     */
    private var isFts5: Boolean? = null

    override fun create(db: SQLiteConnection) {
        if (!enabled) return
        val ftsVersion = versionFinder(db)
        isFts5 = ftsVersion >= 5
        // FTS5: contentless index (no stored content copy) with delete
        // support. fts4/fts3 (bundled driver never selects them) fall back to
        // a plain content-storing table — rowid-explicit insert and
        // delete-by-rowid work there too, only the size win is FTS5-only.
        val columns =
            if (ftsVersion >= 5) {
                "$contentName, content='', contentless_delete=1"
            } else {
                contentName
            }
        db.execSQL("CREATE VIRTUAL TABLE $tableName USING fts$ftsVersion($columns)")

        // Foreign key cleanup for full text search. Deletes by the FTS rowid
        // (= event_headers.row_id); a header with no FTS row (non-searchable
        // kind) deletes nothing, which is a harmless no-op.
        db.execSQL(
            """
                CREATE TRIGGER $triggerName
                AFTER DELETE ON event_headers
                FOR EACH ROW
                BEGIN
                    DELETE FROM $tableName WHERE $tableName.rowid = old.row_id;
                END;
            """,
        )

        createStateTable(db)
    }

    private fun resolveIsFts5(db: SQLiteConnection): Boolean {
        isFts5?.let { return it }
        val sql =
            db.prepare("SELECT sql FROM sqlite_master WHERE type = 'table' AND name = ?").use { stmt ->
                stmt.bindText(1, tableName)
                if (stmt.step()) stmt.getText(0) else ""
            }
        return sql.contains("fts5", ignoreCase = true).also { isFts5 = it }
    }

    /**
     * Watermark for the deferred path: everything with
     * `row_id <= last_row_id` is guaranteed indexed. Idempotent — also
     * used as the v3→v4 migration for databases created before the
     * deferred mode existed; those seeded their FTS synchronously, so
     * the watermark starts at the current MAX(row_id).
     */
    fun createStateTable(db: SQLiteConnection) {
        if (!enabled) return
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $stateTableName (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                last_row_id INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT OR IGNORE INTO $stateTableName (id, last_row_id)
            SELECT 1, COALESCE(MAX(row_id), 0) FROM event_headers
            """.trimIndent(),
        )
    }

    override fun drop(db: SQLiteConnection) {
        db.execSQL("DROP TABLE IF EXISTS $tableName")
    }

    /**
     * Drop the cleanup trigger on its own. [drop] only removes the FTS
     * table; the trigger lives on `event_headers`, so a rebuild that
     * recreates the table without first dropping the trigger would fail
     * with "trigger already exists". (A schema upgrade doesn't hit this
     * because dropping `event_headers` takes its triggers with it.)
     */
    fun dropTrigger(db: SQLiteConnection) {
        db.execSQL("DROP TRIGGER IF EXISTS $triggerName")
    }

    val insertFTS =
        """
        INSERT OR ROLLBACK INTO $tableName (rowid, $contentName)
        VALUES (?, ?)
        """.trimIndent()

    val deleteFTSByRowId =
        """
        DELETE FROM $tableName WHERE rowid = ?
        """.trimIndent()

    fun insert(
        event: Event,
        headerId: Long,
        db: SQLiteConnection,
    ) {
        if (!enabled || deferIndexing) return
        if (event is SearchableEvent) {
            db.prepare(insertFTS).use { stmt ->
                stmt.bindLong(1, headerId)
                stmt.bindText(2, event.indexableContent())
                stmt.step()
            }
        }
    }

    /** The text [insert] would index for [event], or null when it would index nothing. */
    internal fun textOf(event: Event): String? = if (enabled && !deferIndexing && event is SearchableEvent) event.indexableContent() else null

    /**
     * Indexes [texts] (by header row id) late in the transaction that inserted their events, less
     * the rows it displaced or deleted since, and empties it.
     *
     * FTS5 gathers inserts in memory and writes them out as one segment, but it has to write what it
     * gathered whenever a savepoint opens, and every event's insert opens one. Indexed row by row, a
     * batch paid for a segment per event; indexed together it pays for one.
     */
    internal fun flush(
        texts: MutableMap<Long, String>,
        db: SQLiteConnection,
    ) {
        if (texts.isEmpty()) return
        db.prepare("SELECT 1 FROM event_headers WHERE row_id = ?").use { find ->
            db.prepare(insertFTS).use { write ->
                for ((headerId, text) in texts) {
                    find.bindLong(1, headerId)
                    val stillThere = find.step()
                    find.reset()
                    if (!stillThere) continue
                    write.bindLong(1, headerId)
                    write.bindText(2, text)
                    write.step()
                    write.reset()
                }
            }
        }
        texts.clear()
    }

    /**
     * [search] as a `MATCH` expression FTS5 accepts.
     *
     * A person's search is rarely valid FTS5 syntax: `what's`, `c++`, `hello, world!` and
     * `user@example.com` are syntax errors, which reached the client as a CLOSED instead of
     * results. An expression FTS5 parses is used as is, operators included; any other is read as
     * [SearchQuery] reads it, with every term and phrase quoted (FTS5 then splits it into the
     * words it indexed) and `-word` as `NOT`.
     */
    internal fun matchExpression(
        search: String,
        db: SQLiteConnection,
    ): String {
        if (isPlainWords(search)) return search
        // FTS5 reads the expression as a C string: a NUL ends it, inside a quote or not.
        val text = search.replace('\u0000', ' ')
        if (parses(text, db)) return text
        val query = SearchQuery.parse(text)
        return buildString {
            // Side by side is FTS5's implicit AND, which passes over a phrase with no word in it (a
            // dash, an emoji); an explicit AND would find nothing. It binds tighter than NOT.
            for (term in query.terms.split(' ') + query.phrases) {
                if (term.isEmpty()) continue
                if (isNotEmpty()) append(' ')
                appendQuoted(term)
            }
            // Nothing required leaves an empty phrase, which matches nothing: FTS5 has no way to
            // ask for every row but some.
            if (isEmpty()) append("\"\"")
            for (term in query.notTerms + query.notPhrases) {
                append(" NOT ")
                appendQuoted(term)
            }
        }
    }

    /**
     * Whether [search] is only words, some of them a `prefix*`, which needs no asking: FTS5 accepts
     * it, and [parses] on a prefix costs a tenth of the search itself.
     */
    private fun isPlainWords(search: String): Boolean {
        for (i in search.indices) {
            val c = search[i]
            val plain =
                when (c) {
                    ' ', in 'a'..'z', in '0'..'9' -> true
                    '*' -> i > 0 && search[i - 1] != ' ' && search[i - 1] != '*' && (i == search.lastIndex || search[i + 1] == ' ')
                    else -> false
                }
            if (!plain) return false
        }
        return true
    }

    private fun StringBuilder.appendQuoted(text: String) {
        append('"').append(text.replace("\"", "\"\"")).append('"')
    }

    /** Whether FTS5 accepts [expression]. Asked of one row that never exists, so it scores nothing. */
    private fun parses(
        expression: String,
        db: SQLiteConnection,
    ): Boolean =
        try {
            db.prepare("SELECT 1 FROM $tableName WHERE $tableName MATCH ? AND rowid = -1").use { stmt ->
                stmt.bindText(1, expression)
                stmt.step()
            }
            true
        } catch (_: SQLiteException) {
            false
        }

    fun versionFinder(db: SQLiteConnection): Int {
        // Defensive cleanup in case a previous probe left these behind
        // (e.g. a partial create() during an upgrade) — without this,
        // the next CREATE VIRTUAL TABLE would fail with "already exists".
        db.execSQL("DROP TABLE IF EXISTS dummy_fts5")
        db.execSQL("DROP TABLE IF EXISTS dummy_fts4")
        db.execSQL("DROP TABLE IF EXISTS dummy_fts3")

        val (table, version) =
            try {
                try {
                    db.execSQL("CREATE VIRTUAL TABLE dummy_fts5 USING fts5(dummy)")
                    "dummy_fts5" to 5
                } catch (e: SQLiteException) {
                    db.execSQL("CREATE VIRTUAL TABLE dummy_fts4 USING fts4(dummy)")
                    "dummy_fts4" to 4
                }
            } catch (e: SQLiteException) {
                db.execSQL("CREATE VIRTUAL TABLE dummy_fts3 USING fts3(dummy)")
                "dummy_fts3" to 3
            }

        // We only needed the table to probe FTS support — drop it now so
        // re-running create() on an already-probed DB stays idempotent.
        db.execSQL("DROP TABLE $table")

        return version
    }

    override fun deleteAll(db: SQLiteConnection) {
        if (!enabled) return
        db.execSQL("DELETE FROM event_fts")
    }

    /**
     * Wipe and rebuild the whole FTS index from `event_headers`.
     *
     * Wiping is done by dropping and recreating the virtual table, which
     * empties it in O(1) — far cheaper than DELETE-ing every row out of a
     * populated FTS index. The rebuild then streams only the rows whose
     * kind currently parses to a [SearchableEvent] (see
     * [searchableKindsPresent]) so the common non-searchable bulk —
     * reactions, zaps, follow lists — is never deserialised. A single
     * shared INSERT statement is reused across the scan.
     *
     * Must run inside the caller's write transaction.
     */
    fun reindexAll(db: SQLiteConnection) {
        if (!enabled) return
        dropTrigger(db)
        drop(db)
        create(db)
        populateAll(db)
        // The rebuild just wrote every row as its own tiny segment; compact
        // them into one so the first search after a reindex isn't a scan over
        // hundreds of segments.
        optimize(db)
    }

    /**
     * Scan every stored searchable event and insert its derived content into
     * the (already created, empty) FTS index, keyed by `event_headers.row_id`.
     * The caller owns the transaction and the create/drop lifecycle.
     */
    private fun populateAll(db: SQLiteConnection) {
        val kinds = searchableKindsPresent(db)
        if (kinds.isEmpty()) return

        val selectSql = "$SELECT_EVENT_COLUMNS WHERE kind IN (${kinds.joinToString(",")})"

        db.prepare(insertFTS).use { write ->
            db.prepare(selectSql).use { read ->
                while (read.step()) {
                    val event =
                        EventFactory.create<Event>(
                            read.getText(1),
                            read.getText(2),
                            read.getLong(3),
                            read.getInt(4),
                            OptimizedJsonMapper.fromJsonToTagArray(read.getText(5)),
                            read.getContent(6),
                            read.getText(7),
                        )
                    if (event is SearchableEvent) {
                        write.bindLong(1, read.getLong(0))
                        write.bindText(2, event.indexableContent())
                        write.step()
                        write.reset()
                    }
                }
            }
        }
    }

    /**
     * v4 → v5 migration: the pre-v5 index was `fts5(event_header_row_id,
     * content)` with an auto-assigned rowid unrelated to `event_headers`, and
     * it stored a second copy of the content. v5 is the contentless,
     * rowid = row_id schema. The old rowids can't be remapped in place, so the
     * table is dropped and repopulated. Runs inside the migration transaction.
     *
     *  - **synchronous** stores rebuild now (client corpora are small).
     *  - **deferred** stores reset the catch-up watermark to 0 so the relay's
     *    background worker repopulates without a long migration transaction.
     */
    fun migrateV4ToContentless(db: SQLiteConnection) {
        if (!enabled) return
        dropTrigger(db)
        drop(db)
        create(db)
        if (deferIndexing) {
            db.prepare("UPDATE $stateTableName SET last_row_id = 0 WHERE id = 1").use { it.step() }
        } else {
            populateAll(db)
            optimize(db)
        }
    }

    /**
     * Full FTS5 segment compaction — merges the b-tree segments left by
     * incremental inserts into one, so a `MATCH` touches a single segment
     * instead of dozens. Expensive (rewrites the whole index); call it once
     * after a rebuild, not per batch. No-op on the fts4/fts3 fallback.
     */
    fun optimize(db: SQLiteConnection) {
        if (!enabled || !resolveIsFts5(db)) return
        db.prepare("INSERT INTO $tableName($tableName) VALUES ('optimize')").use { it.step() }
    }

    /**
     * Bounded incremental segment merge — does at most [pages] pages of merge
     * work, so it stays cheap enough to run on a periodic maintenance tick
     * while the index keeps growing from deferred catch-up. No-op on the
     * fts4/fts3 fallback.
     */
    fun mergeSegments(
        db: SQLiteConnection,
        pages: Int = 16,
    ) {
        if (!enabled || !resolveIsFts5(db)) return
        db.prepare("INSERT INTO $tableName($tableName, rank) VALUES ('merge', ?)").use { stmt ->
            stmt.bindLong(1, pages.toLong())
            stmt.step()
        }
    }

    /**
     * Process one batch of a resumable rebuild: re-derive the FTS rows
     * for up to [batchSize] events whose `row_id > ` [afterRowId] and
     * whose kind is searchable, ordered by `row_id`.
     *
     * `row_id` is a monotonic AUTOINCREMENT key, so it is a stable
     * cursor that needs no extra bookkeeping. Each event is
     * delete-then-insert, which keeps the batch idempotent (a replay
     * after a crash is harmless) and avoids duplicate FTS rows for
     * events that were already indexed by the normal insert path. Rows
     * not yet reached keep their previous FTS content, so search stays
     * usable while the rebuild is in flight.
     *
     * Must run inside the caller's per-batch write transaction.
     */
    fun reindexBatch(
        db: SQLiteConnection,
        afterRowId: Long,
        batchSize: Int,
    ): FtsReindexProgress {
        if (!enabled) return FtsReindexProgress(cursor = null, processedThisBatch = 0, done = true)
        // A non-positive page would select no rows yet never report done,
        // spinning the caller's loop forever — clamp to at least one.
        val limit = batchSize.coerceAtLeast(1)
        // Pages by row_id alone and skips a non-searchable kind before decoding it. A
        // `SELECT DISTINCT kind` per batch to build a `kind IN (...)` filter walked the whole
        // table every batch, and the page walks the same rows either way.
        val selectSql = SELECT_PAGE_SQL

        var last = afterRowId
        var processed = 0
        db.prepare(deleteFTSByRowId).use { del ->
            db.prepare(insertFTS).use { write ->
                db.prepare(selectSql).use { read ->
                    read.bindLong(1, afterRowId)
                    read.bindLong(2, limit.toLong())
                    while (read.step()) {
                        val rowId = read.getLong(0)
                        // Clear any existing row for this event first so a
                        // replay or an already-indexed event can't duplicate.
                        del.bindLong(1, rowId)
                        del.step()
                        del.reset()

                        last = rowId
                        processed++
                        if (!isSearchableKindCached(read.getInt(4))) continue

                        val event =
                            EventFactory.create<Event>(
                                read.getText(1),
                                read.getText(2),
                                read.getLong(3),
                                read.getInt(4),
                                OptimizedJsonMapper.fromJsonToTagArray(read.getText(5)),
                                read.getContent(6),
                                read.getText(7),
                            )
                        if (event is SearchableEvent) {
                            write.bindLong(1, rowId)
                            write.bindText(2, event.indexableContent())
                            write.step()
                            write.reset()
                        }
                    }
                }
            }
        }

        // Fewer than a full page came back ⇒ we hit the end of the table.
        val done = processed < limit
        return FtsReindexProgress(
            cursor = if (done) null else last.toString(),
            processedThisBatch = processed,
            done = done,
        )
    }

    /**
     * One catch-up step of the deferred path: index up to [batchSize]
     * events past the persisted watermark, then advance it. Returns
     * `true` when the index has caught up with the table (within this
     * transaction's snapshot). Must run inside the caller's write
     * transaction so the watermark advances atomically with the FTS
     * rows it covers — a crash replays the batch, and [reindexBatch]'s
     * delete-then-insert keeps the replay harmless.
     */
    fun catchUpBatch(
        db: SQLiteConnection,
        batchSize: Int,
    ): Boolean {
        if (!enabled) return true

        val watermark =
            db.prepare("SELECT last_row_id FROM $stateTableName WHERE id = 1").use { stmt ->
                if (stmt.step()) stmt.getLong(0) else 0L
            }

        // Unlike [reindexBatch] there is NO per-row delete here: rows past
        // the watermark were never indexed (deferred mode skips insert()),
        // and the watermark advances atomically with the FTS rows it
        // covers, so a crash replay is impossible. (Delete-by-rowid is now
        // O(log n) on the contentless index, so this is purely about not
        // doing redundant work.) Consequence: switching a database back and
        // forth between deferred and synchronous strategies requires a
        // [reindexAll] in between (same rule as a searchable-kinds change).
        val limit = batchSize.coerceAtLeast(1)
        var last = watermark
        var processed = 0
        // Every row past the watermark, a non-searchable kind skipped before decoding: see
        // [reindexBatch]. The `SELECT DISTINCT kind` this ran per batch was a full-table walk on
        // every catch-up step, after every publish batch.
        run {
            db.prepare(insertFTS).use { write ->
                db.prepare(SELECT_PAGE_SQL).use { read ->
                    read.bindLong(1, watermark)
                    read.bindLong(2, limit.toLong())
                    while (read.step()) {
                        last = read.getLong(0)
                        processed++
                        if (!isSearchableKindCached(read.getInt(4))) continue
                        val event =
                            EventFactory.create<Event>(
                                read.getText(1),
                                read.getText(2),
                                read.getLong(3),
                                read.getInt(4),
                                OptimizedJsonMapper.fromJsonToTagArray(read.getText(5)),
                                read.getContent(6),
                                read.getText(7),
                            )
                        if (event is SearchableEvent) {
                            write.bindLong(1, read.getLong(0))
                            write.bindText(2, event.indexableContent())
                            write.step()
                            write.reset()
                        }
                    }
                }
            }
        }

        val done = processed < limit
        val newWatermark =
            if (done) {
                // Scan reached the end of the table: everything visible in
                // this snapshot is indexed.
                db.prepare("SELECT COALESCE(MAX(row_id), 0) FROM event_headers").use { stmt ->
                    stmt.step()
                    stmt.getLong(0)
                }
            } else {
                last
            }

        if (newWatermark != watermark) {
            db.prepare("UPDATE $stateTableName SET last_row_id = ? WHERE id = 1").use { stmt ->
                stmt.bindLong(1, newWatermark)
                stmt.step()
            }
        }
        return done
    }

    /**
     * The distinct kinds present in `event_headers` that currently parse
     * to a [SearchableEvent]. One [EventFactory.probe] per distinct kind
     * decides (a kind whose class is picked by tags answers as its
     * primary class; the insert path still checks each event itself);
     * the result drives a `kind IN (...)` filter on the rebuild scan so
     * non-searchable rows are skipped at the SQL layer.
     */
    private fun searchableKindsPresent(db: SQLiteConnection): List<Int> {
        val out = ArrayList<Int>()
        db.prepare("SELECT DISTINCT kind FROM event_headers").use { stmt ->
            while (stmt.step()) {
                val kind = stmt.getInt(0)
                if (isSearchableKind(kind)) out.add(kind)
            }
        }
        return out
    }

    private fun isSearchableKind(kind: Int): Boolean = EventFactory.probe(kind) is SearchableEvent

    // Whether each kind probes as searchable, so a page probes each kind once. Read and written
    // only by the batch paths, which run on the writer connection.
    private val searchableKinds = HashMap<Int, Boolean>()

    private fun isSearchableKindCached(kind: Int): Boolean = searchableKinds.getOrPut(kind) { isSearchableKind(kind) }

    companion object {
        /** Column order matches the positional `read.getText(1)`…`getText(7)` event rebuilds. */
        private const val SELECT_EVENT_COLUMNS =
            "SELECT row_id, id, pubkey, created_at, kind, tags, content, sig FROM event_headers"

        /** One `row_id`-cursored page of rows, of every kind; binds: cursor, limit. */
        private const val SELECT_PAGE_SQL = "$SELECT_EVENT_COLUMNS WHERE row_id > ? ORDER BY row_id LIMIT ?"
    }
}
