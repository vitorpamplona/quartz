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
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.vitorpamplona.negentropy.storage.IStorage
import com.vitorpamplona.negentropy.storage.PrefixSumStorageVector
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.addressOrNull
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.FtsReindexProgress
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip01Core.store.RawEvent
import com.vitorpamplona.quartz.nip01Core.store.RejectionReason
import com.vitorpamplona.quartz.nip40Expiration.isExpired
import com.vitorpamplona.quartz.nip50Search.strippingSearchExtensions
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip77Negentropy.LiveNegentropyIndex
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

class SQLiteEventStore(
    val driver: SQLiteDriver = BundledSQLiteDriver(),
    val dbName: String? = "events.db",
    val relay: NormalizedRelayUrl? = null,
    val indexStrategy: IndexingStrategy = DefaultIndexingStrategy(),
    val numReaders: Int = 4,
    /**
     * Extra `PRAGMA` statements run on every pooled connection after the
     * built-in configuration (cache size, WAL, busy timeout, …), so they
     * can override it. Deployment-specific tuning goes here — e.g.
     * `PRAGMA mmap_size = 268435456;` or `PRAGMA temp_store = MEMORY;`
     * on server hardware — while the library defaults stay tuned for the
     * app-side stores. Statements must be self-contained SQL.
     */
    val extraPragmas: List<String> = emptyList(),
) {
    companion object {
        /** SQLite's message for the unique index on `event_headers (id)`. */
        private const val DUPLICATE_ID_CONSTRAINT = "UNIQUE constraint failed: event_headers.id"

        /**
         * Common prefix of SQLite's messages for `replaceable_idx` (`kind, pubkey`) and
         * `addressable_idx` (`kind, pubkey, d_tag`) — both start with these two columns.
         */
        private const val SUPERSEDED_CONSTRAINT = "UNIQUE constraint failed: event_headers.kind, event_headers.pubkey"
        const val DATABASE_VERSION = 8

        /** Rows one kind 5 or vanish may delete and still be removed from the live index one by one. */
        private const val ITEMIZE_LIMIT = 1024

        /** Events whose text a [Transaction] gathers before it indexes them; see [FullTextSearchModule.flush]. */
        private const val MAX_PENDING_TEXT = 1024
    }

    val seedModule = SeedModule()

    val fullTextSearchModule =
        FullTextSearchModule(
            indexStrategy.indexFullTextSearch,
            indexStrategy.deferFullTextSearchIndexing,
        )
    val eventIndexModule =
        EventIndexesModule(
            seedModule::hasher,
            indexStrategy,
        )

    val replaceableModule = ReplaceableModule()
    val addressableModule = AddressableModule()
    val ephemeralModule = EphemeralModule()

    val deletionModule = DeletionRequestModule(seedModule::hasher)
    val expirationModule = ExpirationModule()
    val rightToVanishModule = RightToVanishModule(seedModule::hasher)

    val queryBuilder =
        QueryBuilder(
            fullTextSearchModule,
            seedModule::hasher,
            indexStrategy,
        )

    /**
     * Always-current `(created_at, id)` set for NIP-77 (see
     * [IndexingStrategy.maintainLiveNegentropyIndex]). Populated lazily
     * by the first [liveNegentropySnapshot]; kept current by the write
     * paths through a [LiveIndexDelta] applied only after each
     * transaction commits, so a rolled-back row never leaks into it.
     */
    val liveNegentropyIndex: LiveNegentropyIndex? =
        if (indexStrategy.maintainLiveNegentropyIndex) LiveNegentropyIndex() else null

    /**
     * Bumped by every write that may have removed stored rows (deletes, expiry, a kind 5 or a
     * vanish that deleted something). Inserts alone only grow the stored set, so a full set found
     * over a serve cap stays over it until this moves ([overCap]). Written under the writer mutex.
     */
    @Volatile
    private var removalGeneration = 0L

    /**
     * A kind 5 or a vanish in the open transaction deleted rows: [removalGeneration] moves once it
     * committed ([publishRemovals]). Bumped inside the transaction, a reader could read the new
     * generation, scan the snapshot from before the commit and remember "over the cap" under a
     * generation that stays current after it. Under the writer mutex.
     */
    private var removalPending = false

    private class OverCap(
        val removalGeneration: Long,
        val maxEntries: Int,
    )

    /**
     * The full set was over this cap when [OverCap.removalGeneration] was current. Without it,
     * every full-set NEG-OPEN of a corpus past `maxSyncEvents` rescanned `maxEntries + 1` rows,
     * under the writer mutex, to build nothing.
     */
    @Volatile
    private var overCap: OverCap? = null

    /**
     * Deltas committed while the live index is rebuilt from a reader's scan, replayed onto the
     * scan once it is done; null when no rebuild runs. Under the writer mutex.
     */
    @Volatile
    private var rebuildLog: ArrayList<LiveIndexDelta>? = null

    /** A removal that could not be itemized landed during the rebuild: its scan may be stale. Under the writer mutex. */
    private var rebuildPoisoned = false

    /** One live-index rebuild at a time. */
    private val rebuildMutex = Mutex()

    /** Full-set scans the live index ran to rebuild itself; for tests. */
    @Volatile
    internal var liveIndexScans = 0L
        private set

    /** Commits a live-index rebuild replayed onto its scan, having landed while it ran; for tests. */
    @Volatile
    internal var liveIndexReplayed = 0L
        private set

    private fun isKnownOverCap(maxEntries: Int): Boolean {
        val known = overCap ?: return false
        return known.removalGeneration == removalGeneration && maxEntries <= known.maxEntries
    }

    /**
     * Moves [removalGeneration] for the removals [innerInsertEvent] recorded, once their transaction
     * ended. A rolled-back one leaves it set, which only costs one rescan. Under the writer mutex.
     */
    private fun publishRemovals() {
        if (!removalPending) return
        removalPending = false
        removalGeneration++
    }

    /** Drops the live index, and marks anything that counted on the stored set staying as it was. Under the writer mutex. */
    private fun invalidateLiveIndex() {
        liveNegentropyIndex?.invalidate()
        removalGeneration++
        if (rebuildLog != null) rebuildPoisoned = true
    }

    val modules =
        listOf(
            seedModule,
            eventIndexModule,
            replaceableModule,
            addressableModule,
            ephemeralModule,
            deletionModule,
            expirationModule,
            rightToVanishModule,
            fullTextSearchModule,
        )

    @Volatile
    private var closed = false

    private val lazyPool = lazy { openPool() }
    val pool: SQLiteConnectionPool by lazyPool

    private fun openPool(): SQLiteConnectionPool {
        check(!closed) { "The event store is closed" }
        val pool = newPool()
        if (closed) {
            pool.close()
            error("The event store is closed")
        }
        return pool
    }

    private fun newPool() =
        SQLiteConnectionPool(
            driver = driver,
            dbName = dbName,
            numReaders = numReaders,
            onConfigure = { db ->
                // Without busy_timeout, BEGIN IMMEDIATE returns SQLITE_BUSY
                // the instant another connection holds a conflicting lock —
                // e.g. a WAL auto-checkpoint or a reader transiently
                // upgrading its snapshot. With it, SQLite retries internally
                // for up to N ms before giving up. Matches Room's default.
                // First of all: the pragmas below read the file, which a
                // second process may be creating right now.
                db.execSQL("PRAGMA busy_timeout = 5000;")

                // 32MB memory cache (per-connection).
                db.execSQL("PRAGMA cache_size=-32000;")

                // Make sure the FKs are sane (per-connection).
                db.execSQL("PRAGMA foreign_keys = ON;")

                // SQLite implements mutations by appending them to a log,
                // which it occasionally compacts into the database. This
                // is called Write-Ahead Logging (WAL). Setting it on the
                // first connection is enough — `journal_mode` is
                // database-wide; subsequent connections inherit it.
                db.execSQL("PRAGMA journal_mode = WAL;")

                // The DB can be corrupted if the OS shuts down before
                // sync, which generally doesn't happen on Android.
                db.execSQL("PRAGMA synchronous = OFF;")

                // A reset log keeps its largest size on disk for good otherwise: one
                // vanish or migration left hundreds of MB behind. See
                // SQLiteConnectionPool.resetWalIfLarge.
                db.execSQL("PRAGMA journal_size_limit = ${SQLiteConnectionPool.WAL_KEPT_BYTES};")

                // Deployment overrides last, so they win over the defaults.
                extraPragmas.forEach { db.execSQL(it) }
            },
            // Known limit: a migration runs in one write transaction at open, and some build an
            // index over every row (v7's query_by_owner_created). A second process opening the
            // same file meanwhile waits busy_timeout (5 s) for it and can fail its open with
            // SQLITE_BUSY on a large database; it opens fine once retried. One process per file
            // is the supported deployment.
            onMigrate = { db ->
                val foundVersion = getUserVersion(db)
                // A version goes in with its tables. With none, a second process may be creating them
                // right now: only the write lock tells that from tables that never had one.
                if (foundVersion > 0) checkIsAStore(db, foundVersion)
                if (foundVersion < DATABASE_VERSION) {
                    db.transaction {
                        // Asked again under the write lock: a second process opening the same new
                        // file may have created or upgraded it while this one waited.
                        val currentVersion = getUserVersion(this)
                        checkIsAStore(this, currentVersion)
                        if (currentVersion == 0) {
                            onCreate(this)
                        } else {
                            onUpgrade(this, currentVersion, DATABASE_VERSION)
                        }
                        if (currentVersion < DATABASE_VERSION) setUserVersion(this, DATABASE_VERSION)
                    }
                }
                // Flag-gated indexes are runtime config, not schema: a
                // deployment that flips an IndexingStrategy flag on an
                // existing DB gets the index built here (idempotent,
                // one-time cost), with no user_version bump involved.
                eventIndexModule.ensureOptionalIndexes(db)
            },
        )

    /**
     * Refuses a file these tables can't be made or read in, saying why: it failed on the first
     * `CREATE TABLE` or on every query instead.
     */
    private fun checkIsAStore(
        db: SQLiteConnection,
        version: Int,
    ) {
        val hasEvents = db.queryInt("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'event_headers'") > 0
        check(version == 0 || hasEvents) { "$dbName is a database of version $version with no events table: not an event store" }
        check(version > 0 || !hasEvents) {
            "$dbName has an events table but no version, as `sqlite3 .dump` leaves it. Run `PRAGMA user_version = N` on it, with the N the original had ($DATABASE_VERSION is the current one)"
        }
        if (version > DATABASE_VERSION) Log.w("SQLiteEventStore") { "$dbName is version $version, from a newer release than this one, which knows $DATABASE_VERSION" }
    }

    private fun getUserVersion(db: SQLiteConnection): Int = db.queryInt("PRAGMA user_version")

    private fun SQLiteConnection.queryInt(sql: String): Int =
        prepare(sql).use { stmt ->
            stmt.step()
            stmt.getInt(0)
        }

    private fun setUserVersion(
        db: SQLiteConnection,
        version: Int,
    ) {
        db.execSQL("PRAGMA user_version = $version")
    }

    fun onCreate(db: SQLiteConnection) {
        modules.forEach {
            it.create(db)
        }
    }

    fun onUpgrade(
        db: SQLiteConnection,
        oldVersion: Int,
        newVersion: Int,
    ) {
        // Handle all intermediate versions
        for (version in oldVersion..<newVersion) {
            when (version) {
                1 -> {
                    // Upgrade from version 1 to 2
                    // We changed event_tags to use a probabilistic hash as tag
                    modules.reversed().forEach { it.drop(db) }
                    modules.forEach { it.create(db) }
                }

                2 -> {
                    // Upgrade from version 2 to 3: authors-only query index
                    // (created only for strategies that opt in).
                    eventIndexModule.migrateV2AddPubkeyIndex(db)
                }

                3 -> {
                    // Upgrade from version 3 to 4: deferred-FTS watermark.
                    // Pre-v4 rows were indexed synchronously, so the
                    // watermark seeds at the current MAX(row_id).
                    fullTextSearchModule.createStateTable(db)
                }

                4 -> {
                    // Upgrade from version 4 to 5: the FTS index became a
                    // contentless table keyed by event_headers.row_id. The old
                    // rowids can't be remapped, so drop and repopulate.
                    fullTextSearchModule.migrateV4ToContentless(db)
                }

                5 -> {
                    // Upgrade from version 5 to 6: kind 5 and kind 62 events are no
                    // longer blocked by a kind 5 that names them (NIP-09 / NIP-62).
                    deletionModule.migrateV5ExemptDeletionAndVanishRequests(db)
                }

                6 -> {
                    // Upgrade from version 6 to 7: the index the vanish trigger's delete walks.
                    rightToVanishModule.migrateV6AddOwnerIndex(db)
                }

                7 -> {
                    // Upgrade from version 7 to 8: event_tags clustered by event, and an
                    // address for the kinds Quartz has no class for.
                    eventIndexModule.migrateV7ClusterTags(db)
                    eventIndexModule.migrateV7AddressUnknownKinds(db)
                }
            }
        }
    }

    suspend fun clearDB() {
        pool.useWriter { db ->
            db.transaction { modules.reversed().forEach { it.deleteAll(this) } }
            invalidateLiveIndex()
        }
    }

    suspend fun vacuum() =
        pool.useWriter { db ->
            // VACUUM: Rebuilds the database file, reclaiming unused space
            // and reducing fragmentation.
            db.execSQL("VACUUM")
        }

    /**
     * True when something must drive [ftsCatchUp] for NIP-50 to work —
     * i.e. the strategy defers tokenization off the insert path. The
     * relay server wires a background worker (and a pre-search drain)
     * when this is set.
     */
    val needsFtsCatchUp: Boolean =
        indexStrategy.indexFullTextSearch && indexStrategy.deferFullTextSearchIndexing

    /**
     * One deferred-FTS catch-up batch; returns `true` once the index has
     * caught up with the table. Each batch is its own write transaction,
     * so publishes interleave between batches instead of stalling behind
     * a long rebuild.
     */
    suspend fun ftsCatchUp(batchSize: Int = 1000): Boolean =
        pool.useWriter { db ->
            var done = false
            db.transaction {
                done = fullTextSearchModule.catchUpBatch(this, batchSize)
            }
            done
        }

    suspend fun analyse() =
        pool.useWriter { db ->
            // ANALYZE: Collects statistics about tables and indices
            // to help the query planner optimize queries.
            db.execSQL("ANALYZE")
        }

    /**
     * Incremental planner-statistics refresh for long-running relays.
     * `PRAGMA optimize` re-analyzes only tables whose content changed
     * enough to matter, and `analysis_limit` bounds each table's scan —
     * so a periodic call stays cheap (typically no-op) while keeping the
     * planner from drifting onto the wrong index as the corpus grows.
     * Runs on the writer connection; call it off the hot path.
     */
    suspend fun optimize() =
        pool.useWriter { db ->
            db.execSQL("PRAGMA analysis_limit = 400;")
            db.execSQL("PRAGMA optimize;")
            // Fold a bounded FTS segment merge into the same periodic
            // maintenance tick: incremental (and deferred catch-up) inserts
            // leave the NIP-50 index as many small segments, and a MATCH
            // queries every one. Bounded so the tick stays cheap; a no-op when
            // there is nothing to merge or FTS is off.
            fullTextSearchModule.mergeSegments(db)
        }

    /**
     * Live-index mutations gathered during one write transaction and
     * applied only after its COMMIT — a rolled-back row (savepoint or
     * whole-transaction failure) must never reach the index, and the
     * index must never advertise an id before it is durable. `null`
     * when [liveNegentropyIndex] is off: zero cost on the write path.
     */
    internal class LiveIndexDelta {
        /**
         * A set (not a list) so a row displaced by a LATER row of the
         * same transaction can be cancelled in O(1) — see
         * [recordAccepted]. Unique ids make duplicates impossible.
         */
        val added = LinkedHashSet<IdAndTime>()
        val removed = ArrayList<IdAndTime>()

        /**
         * Set when a row's side effects delete OTHER rows in ways this
         * delta can't itemize (kind-5 targets, vanish-by-pubkey). The
         * whole index is dropped and lazily rebuilt from one scan.
         */
        var invalidateAll = false
    }

    /**
     * Starts delta tracking for a write transaction, or `null` when there
     * is nothing to track — index off, or not (yet) populated. An
     * unpopulated index is covered by its next [LiveNegentropyIndex.rebuild]
     * scan instead, so ingest pays zero bookkeeping until the first
     * NEG-OPEN actually builds the index.
     *
     * MUST be called while already holding the writer connection: the
     * populated check races [liveNegentropySnapshot]'s rebuild otherwise
     * (rebuild flips `populated` under the writer mutex — deciding out
     * here could skip tracking for a transaction that commits after the
     * rebuild's scan, silently losing its rows).
     */
    private fun newDeltaOrNull(): LiveIndexDelta? = if (liveNegentropyIndex?.isPopulated() == true || rebuildLog != null) LiveIndexDelta() else null

    /**
     * Records one successfully inserted row into the pending delta. [removedRows] are the rows its
     * side effects deleted (a kind 5's targets, a vanish's victims), itemized before the insert;
     * null when there were too many to itemize, which drops the index instead.
     */
    private fun LiveIndexDelta.recordAccepted(
        event: Event,
        displaced: IdAndTime?,
        removedRows: Collection<IdAndTime>?,
    ) {
        if (removedRows == null) {
            invalidateAll = true
            return
        }
        // A kind 5 or a vanish used to drop the whole index whenever it deleted anything, and a
        // vanish even when it deleted nothing: one rebuild scan per such event, which any author
        // could trigger at will by deleting their own note. The rows are itemized instead.
        removedRows.forEach { if (!added.remove(it)) removed += it }
        // A row displaced by this insert that was added earlier in the
        // SAME transaction (two versions of one replaceable in one
        // batch) was never in the live index: cancel its pending add.
        // Queueing a remove instead would no-op against the index and
        // let the stale add through — advertising a dead id.
        displaced?.let { if (!added.remove(it)) removed += it }
        added += IdAndTime(event.createdAt, event.id)
    }

    private fun applyAfterCommit(delta: LiveIndexDelta?) {
        val index = liveNegentropyIndex ?: return
        if (delta == null) return
        if (delta.invalidateAll) {
            invalidateLiveIndex()
            return
        }
        // A rebuild is scanning on a reader: it replays this onto its scan once done.
        rebuildLog?.let {
            it.add(delta)
            return
        }
        applyTo(index, delta)
    }

    private fun applyTo(
        index: LiveNegentropyIndex,
        delta: LiveIndexDelta,
    ) {
        index.apply(delta.removed, delta.added)
    }

    /**
     * The row the replaceable/addressable BEFORE-INSERT trigger is about
     * to delete for [event], or `null` when nothing will be displaced.
     * Must run *before* the insert (the trigger fires during it) and
     * mirrors the trigger predicates exactly — including the NIP-01
     * lowest-id-wins tie-break. At most one row can match thanks to the
     * partial unique indexes, and the same indexes make this lookup
     * O(log n). Only called when the live index is on.
     */
    private fun displacedBy(
        event: Event,
        db: SQLiteConnection,
    ): IdAndTime? {
        val addressable = event.kind.isAddressable()
        val sql =
            when {
                event.kind.isReplaceable() -> {
                    """
                    SELECT created_at, id FROM event_headers
                    WHERE kind = ? AND pubkey = ?
                      AND (created_at < ? OR (created_at = ? AND id > ?))
                    """.trimIndent()
                }

                addressable -> {
                    """
                    SELECT created_at, id FROM event_headers
                    WHERE kind = ? AND pubkey = ? AND d_tag = ?
                      AND kind >= 30000 AND kind < 40000
                      AND (created_at < ? OR (created_at = ? AND id > ?))
                    """.trimIndent()
                }

                else -> {
                    return null
                }
            }
        db.prepare(sql).use { stmt ->
            var i = 1
            stmt.bindLong(i++, event.kind.toLong())
            stmt.bindText(i++, event.pubKey)
            if (addressable) stmt.bindText(i++, event.addressOrNull()!!.dTag)
            stmt.bindLong(i++, event.createdAt)
            stmt.bindLong(i++, event.createdAt)
            stmt.bindText(i, event.id)
            if (!stmt.step()) return null
            return IdAndTime(stmt.getLong(0), stmt.getText(1))
        }
    }

    private fun innerInsertEvent(
        event: Event,
        db: SQLiteConnection,
        delta: LiveIndexDelta? = null,
        pendingText: MutableMap<Long, String>? = null,
    ) {
        val displaced = if (delta != null) displacedBy(event, db) else null
        val headerId = eventIndexModule.insert(event, db)
        // What a kind 5 will delete, itemized for the live index while it still exists.
        val deleting = if (delta != null) deletionModule.rowsDeletedBy(event, db, ITEMIZE_LIMIT) else emptySet()
        val deletedRows = deletionModule.insert(event, db)
        expirationModule.insert(event, headerId, db)
        // Read here, so an event whose text cannot be read fails alone and not the batch it came in.
        val text = if (pendingText == null) null else fullTextSearchModule.textOf(event)
        if (pendingText == null) fullTextSearchModule.insert(event, headerId, db)
        // Likewise what a vanish will delete: one row is enough to know it deletes anything.
        val vanishing = rightToVanishModule.rowsVanishedBy(event, relay, db, if (delta != null) ITEMIZE_LIMIT + 1 else 1)
        rightToVanishModule.insert(event, relay, headerId, db)
        // Published after the commit; conservative on a rollback: a stale "something was removed" only costs one rescan.
        if (deletedRows > 0 || vanishing.isNotEmpty()) removalPending = true
        // After the last statement that can fail, so a row rolled back leaves no text behind.
        // A row rolled back hands its id to the next one, whose text, or lack of one, replaces it.
        if (text != null) pendingText?.put(headerId, text) else pendingText?.remove(headerId)
        if (delta != null) {
            val removed =
                when {
                    deleting == null || (deletedRows > 0 && deleting.size != deletedRows) -> null
                    vanishing.size > ITEMIZE_LIMIT -> null
                    vanishing.isEmpty() -> deleting
                    else -> deleting + vanishing
                }
            delta.recordAccepted(event, displaced, removed)
        }
    }

    suspend fun insertEvent(event: Event) {
        if (event.isExpired()) throw SQLiteException(RejectionReason.EXPIRED)
        if (event.kind.isEphemeral()) return

        pool.useWriter { db ->
            val delta = newDeltaOrNull()
            try {
                db.transaction {
                    innerInsertEvent(event, this, delta)
                }
            } finally {
                publishRemovals()
            }
            // Still holding the writer mutex: the transaction above has
            // committed, and applying here keeps index updates in exact
            // commit order across every writer (and the rebuild, which
            // also runs under this mutex).
            applyAfterCommit(delta)
        }
    }

    /**
     * Group-commit batch insert with per-row error isolation via
     * SAVEPOINTs. Acquires the writer mutex once and wraps every
     * inserts in a single outer transaction so the WAL append + sync
     * cost is paid once for the whole batch.
     *
     * Per-row contract:
     *  - Validation errors (expired) and per-row INSERT failures
     *    (UNIQUE constraint, etc.) ROLLBACK only that row's savepoint;
     *    other rows commit.
     *  - A failure that ended the whole transaction (see [atomically])
     *    throws: the rows before it are gone too.
     *  - Ephemeral kinds are accepted without writing — the live
     *    stream still surfaces them; persistence is intentionally a
     *    no-op per NIP-01.
     *
     * Text is indexed once for the whole batch, after its last row
     * ([FullTextSearchModule.flush]); a failure there fails the batch.
     *
     * Outer-commit failure throws; per the IEventStore contract a
     * throw means "nothing in this batch was written", and the
     * IngestQueue converts it to per-event `Failed`.
     */
    suspend fun batchInsertEvents(events: List<Event>): List<IEventStore.InsertOutcome> {
        if (events.isEmpty()) return emptyList()
        val outcomes = ArrayList<IEventStore.InsertOutcome>(events.size)
        pool.useWriter { db ->
            val delta = newDeltaOrNull()
            try {
                val pendingText = LinkedHashMap<Long, String>()
                db.transaction {
                    events.forEach { event ->
                        outcomes.add(insertWithSavepoint(event, this, delta, pendingText))
                    }
                    fullTextSearchModule.flush(pendingText, this)
                }
            } finally {
                publishRemovals()
            }
            // Post-commit, pre-mutex-release: see insertEvent.
            applyAfterCommit(delta)
        }
        return outcomes
    }

    private fun insertWithSavepoint(
        event: Event,
        db: SQLiteConnection,
        delta: LiveIndexDelta?,
        pendingText: MutableMap<Long, String>,
    ): IEventStore.InsertOutcome {
        if (event.isExpired()) {
            return IEventStore.InsertOutcome.Rejected(RejectionReason.EXPIRED)
        }
        if (event.kind.isEphemeral()) return IEventStore.InsertOutcome.Accepted

        // The delta records this row only after every module insert
        // succeeded (last step of innerInsertEvent), so a savepoint
        // rollback leaves the pending delta untouched.
        return db.atomically(onFailure = { classifyRowError(it, event, db) }) {
            innerInsertEvent(event, db, delta, pendingText)
            IEventStore.InsertOutcome.Accepted
        }
    }

    /**
     * Runs [body] so that a failure undoes [body] alone, by a SAVEPOINT, and is then answered by
     * [onFailure], which may read the database: what it reads can end the transaction too.
     *
     * On a full disk or an I/O error SQLite may end the whole transaction instead, and with it every
     * savepoint. Nothing said so: the batch went on outside any transaction, each later row
     * committed by itself, and the rows before the error, reported as stored, were gone. The
     * savepoint missing is how it shows, on every driver: then this throws [TransactionLostException].
     */
    private inline fun <T> SQLiteConnection.atomically(
        onFailure: (Throwable) -> T,
        body: () -> T,
    ): T {
        // One name for every row: each savepoint is released before the next opens, and a
        // per-row name would put two new SQL strings in the statement cache per row.
        execSQL("SAVEPOINT ev")
        try {
            val result = body()
            execSQL("RELEASE SAVEPOINT ev")
            return result
        } catch (e: Throwable) {
            try {
                execSQL("ROLLBACK TRANSACTION TO SAVEPOINT ev")
                val answer = onFailure(e)
                execSQL("RELEASE SAVEPOINT ev")
                return answer
            } catch (rollbackError: Throwable) {
                e.addSuppressed(rollbackError)
                throw TransactionLostException(e)
            }
        }
    }

    private class TransactionLostException(
        cause: Throwable,
    ) : IllegalStateException("The transaction was rolled back: ${cause.message}", cause)

    /**
     * Which side failed decides whether the caller may drop the event.
     * Policy refusals are recognizable — every schema trigger RAISEs with
     * a `blocked:` prefix, the immutability guards say "not allowed", and
     * a duplicate id is a constraint violation. Anything else (disk full,
     * I/O error, schema drift) is the store failing to write an acceptable
     * event: `Failed`, so a rising count is loud instead of blending into
     * the duplicate tally.
     *
     * Message text is the fast path, not the contract: which exception a
     * driver throws and what it puts in `getMessage()` is the driver's
     * business. Android's `SQLiteConnection` wraps constraint failures in
     * an `android.database.SQLException` carrying a **null** message,
     * where the bundled JVM driver spells out
     * `UNIQUE constraint failed: …`. Classifying off text alone therefore
     * turned every duplicate into a `Failed` on Android — an `OK false`
     * the client retries forever. So [db] is asked instead: this runs after
     * the savepoint rollback, so the connection shows the pre-insert state
     * and the two questions that separate a duplicate from a genuine write
     * failure ("is this id already here?", "does a stored version already
     * beat this one?") have exact answers, on every driver.
     */
    private fun classifyRowError(
        e: Throwable,
        event: Event,
        db: SQLiteConnection,
    ): IEventStore.InsertOutcome {
        val message = e.message ?: e::class.simpleName ?: RejectionReason.INSERT_FAILED
        // A second copy of an event the store already holds trips the unique index on
        // event_headers.id. That is not a refusal of the event but a statement that it
        // is already here, and NIP-01 has a dedicated answer for it (`OK true` with the
        // `duplicate:` prefix) — so name it, instead of leaking SQLite's constraint text
        // for the session to turn into a rejection the client then retries or reports.
        if (message.contains(DUPLICATE_ID_CONSTRAINT)) {
            return IEventStore.InsertOutcome.Rejected(RejectionReason.DUPLICATE)
        }
        // Trigger RAISEs and the immutability guards name themselves, and leave no
        // database-visible trace to ask about, so they are decided by text alone.
        val namedRefusal =
            message.contains("blocked:") ||
                message.contains("duplicate:") ||
                message.contains(RejectionReason.PREFIX_REPLACED) ||
                message.contains("not allowed")
        if (namedRefusal) return IEventStore.InsertOutcome.Rejected(message)

        // Ask the database the two questions the unique indexes answer, in the
        // order that makes the answer driver-independent. The id question goes
        // first because *which* index a re-offered replaceable event trips is up
        // to SQLite: re-inserting a stored replaceable byte-for-byte violates
        // both `event_headers.id` and `replaceable_idx`, and only the id lookup
        // says the same thing on every driver ("already have this event" — which
        // is also the truer sentence). It costs one point lookup on an already
        // open connection, on the rejected path only.
        if (isAlreadyStored(event.id, db)) {
            return IEventStore.InsertOutcome.Rejected(RejectionReason.DUPLICATE)
        }
        // The replaceable / addressable unique indexes fire only when the supersession
        // trigger found nothing older to delete, i.e. the stored version already wins
        // (STORE-W01/W02). Nothing was written, so REPLACED: `OK false`, not a duplicate.
        if (message.contains(SUPERSEDED_CONSTRAINT) || isSupersededByStored(event, db)) {
            return IEventStore.InsertOutcome.Rejected(RejectionReason.REPLACED)
        }

        return if (message.contains("constraint", ignoreCase = true)) {
            IEventStore.InsertOutcome.Rejected(message)
        } else {
            IEventStore.InsertOutcome.Failed(message)
        }
    }

    /**
     * Whether [id] is already in `event_headers` — the unique index on
     * `event_headers.id` restated as a question, for drivers that don't say
     * which index they tripped. Any failure answers "no": the point is to
     * recognize a duplicate, and a connection too broken to answer is a
     * write failure, which is what the caller falls through to.
     */
    private fun isAlreadyStored(
        id: String,
        db: SQLiteConnection,
    ): Boolean =
        runCatching {
            db.prepare("SELECT 1 FROM event_headers WHERE id = ? LIMIT 1").use { stmt ->
                stmt.bindText(1, id)
                stmt.step()
            }
        }.getOrDefault(false)

    /**
     * Whether a stored version already beats [event] at its replaceable /
     * addressable coordinate (STORE-W01/W02) — the exact complement of
     * [displacedBy]'s predicate, so a stored row that the supersession
     * trigger *would* have deleted doesn't count. That precision matters
     * here: this is the fallback for unrecognized failures, and a disk
     * error while inserting a winning replaceable event must stay `Failed`
     * rather than be reported as having lost to a stored version. An equal id is the
     * duplicate case and is answered before this one.
     */
    private fun isSupersededByStored(
        event: Event,
        db: SQLiteConnection,
    ): Boolean {
        val addressable = event.kind.isAddressable()
        val sql =
            when {
                event.kind.isReplaceable() -> {
                    """
                    SELECT 1 FROM event_headers
                    WHERE kind = ? AND pubkey = ?
                      AND (created_at > ? OR (created_at = ? AND id < ?))
                    LIMIT 1
                    """.trimIndent()
                }

                addressable -> {
                    """
                    SELECT 1 FROM event_headers
                    WHERE kind = ? AND pubkey = ? AND d_tag = ?
                      AND kind >= 30000 AND kind < 40000
                      AND (created_at > ? OR (created_at = ? AND id < ?))
                    LIMIT 1
                    """.trimIndent()
                }

                else -> {
                    return false
                }
            }
        return runCatching {
            db.prepare(sql).use { stmt ->
                var i = 1
                stmt.bindLong(i++, event.kind.toLong())
                stmt.bindText(i++, event.pubKey)
                if (addressable) stmt.bindText(i++, event.addressOrNull()!!.dTag)
                stmt.bindLong(i++, event.createdAt)
                stmt.bindLong(i++, event.createdAt)
                stmt.bindText(i, event.id)
                stmt.step()
            }
        }.getOrDefault(false)
    }

    inner class Transaction internal constructor(
        val db: SQLiteConnection,
        private val delta: LiveIndexDelta?,
    ) : IEventStore.ITransaction {
        private val pendingText = LinkedHashMap<Long, String>()

        override fun insert(event: Event) {
            check(!ended) { "The transaction has ended" }
            if (event.isExpired()) throw SQLiteException(RejectionReason.EXPIRED)
            if (event.kind.isEphemeral()) return

            lost?.let { throw it }
            // The body may catch a failure and carry on: nothing of the event may stay behind then.
            val failure =
                try {
                    db.atomically<Throwable?>(onFailure = { it }) {
                        innerInsertEvent(event, db, delta, pendingText)
                        null
                    }
                } catch (e: TransactionLostException) {
                    lost = e
                    e
                }
            if (failure != null) throw failure
            // An import can put a whole archive in one transaction: keep the text it holds bounded.
            if (pendingText.size >= MAX_PENDING_TEXT) flushText()
        }

        /** Failing part way it leaves events stored that no search finds, so the transaction must not commit. */
        internal fun flushText() =
            try {
                fullTextSearchModule.flush(pendingText, db)
            } catch (e: Throwable) {
                lost = e
                throw e
            }

        /** One kept past its body would write with no transaction, on a connection someone else is using. */
        internal var ended = false

        /** Set once the transaction can't be committed whatever [body][transaction] does: SQLite ended it, or [flushText] failed. */
        internal var lost: Throwable? = null
            private set
    }

    suspend fun transaction(body: Transaction.() -> Unit) {
        pool.useWriter { db ->
            val delta = newDeltaOrNull()
            try {
                db.transaction {
                    val tx = Transaction(this, delta)
                    try {
                        tx.body()
                    } finally {
                        tx.ended = true
                    }
                    tx.lost?.let { throw it }
                    tx.flushText()
                }
            } finally {
                publishRemovals()
            }
            // Post-commit, pre-mutex-release: see insertEvent.
            applyAfterCommit(delta)
        }
    }

    // Every filter-accepting read/delete strips NIP-50 extension tokens at
    // this boundary: FTS5 treats `:` as column-filter syntax, so a raw
    // `include:spam` reaching MATCH raises "no such column" instead of
    // matching. This store implements no extensions, and NIP-50 says
    // unsupported extensions are ignored — an extensions-only search
    // therefore collapses to an unconstrained query, not match-nothing.
    // Stores that DO interpret extensions receive the raw string from the
    // relay layer and make their own call (see the IEventStore contract).

    suspend fun <T : Event> query(filter: Filter): List<T> = pool.useReader { queryBuilder.query(filter.strippingSearchExtensions(), it) }

    suspend fun <T : Event> query(filters: List<Filter>): List<T> = pool.useReader { queryBuilder.query(filters.strippingSearchExtensions(), it) }

    suspend fun <T : Event> query(
        filter: Filter,
        onEach: (T) -> Unit,
    ) = pool.useReader { queryBuilder.query(filter.strippingSearchExtensions(), it, onEach) }

    suspend fun <T : Event> query(
        filters: List<Filter>,
        onEach: (T) -> Unit,
    ) = pool.useReader { queryBuilder.query(filters.strippingSearchExtensions(), it, onEach) }

    suspend fun rawQuery(filter: Filter): List<RawEvent> = pool.useReader { queryBuilder.rawQuery(filter.strippingSearchExtensions(), it) }

    suspend fun rawQuery(filters: List<Filter>): List<RawEvent> = pool.useReader { queryBuilder.rawQuery(filters.strippingSearchExtensions(), it) }

    suspend fun rawQuery(
        filter: Filter,
        onEach: (RawEvent) -> Unit,
    ) = pool.useReader { queryBuilder.rawQuery(filter.strippingSearchExtensions(), it, onEach) }

    suspend fun rawQuery(
        filters: List<Filter>,
        onEach: (RawEvent) -> Unit,
    ) = pool.useReader { queryBuilder.rawQuery(filters.strippingSearchExtensions(), it, onEach) }

    suspend fun planQuery(filter: Filter) = pool.useReader { queryBuilder.planQuery(filter.strippingSearchExtensions(), seedModule.hasher(it), it) }

    suspend fun planQuery(filters: List<Filter>) = pool.useReader { queryBuilder.planQuery(filters.strippingSearchExtensions(), seedModule.hasher(it), it) }

    suspend fun count(filter: Filter): Int = pool.useReader { queryBuilder.count(filter.strippingSearchExtensions(), it) }

    suspend fun count(filters: List<Filter>): Int = pool.useReader { queryBuilder.count(filters.strippingSearchExtensions(), it) }

    suspend fun authorsMissingOutbox(): List<HexKey> = pool.useReader { queryBuilder.authorsMissingKind(AdvertisedRelayListEvent.KIND, it) }

    suspend fun snapshotIdsForNegentropy(
        filters: List<Filter>,
        maxEntries: Int? = null,
        onProgress: ((collected: Int) -> Unit)? = null,
    ): List<IdAndTime> = pool.useReader { queryBuilder.snapshotIdsForNegentropy(filters.strippingSearchExtensions(), it, maxEntries, onProgress) }

    // The invalidate() calls below run INSIDE useWriter: dropping the
    // index while still holding the mutex means no NEG-OPEN can seal a
    // snapshot that still advertises the just-deleted rows, and a
    // concurrent rebuild (also writer-mutexed) can't complete only to
    // have its fresh content thrown away by a late invalidate.

    suspend fun delete(filter: Filter) {
        pool.useWriter {
            queryBuilder.delete(filter.strippingSearchExtensions(), it)
            // Delete-by-filter can't itemize what it removed; drop the
            // live index and let the next NEG-OPEN rebuild from one scan.
            invalidateLiveIndex()
        }
    }

    suspend fun delete(filters: List<Filter>) {
        pool.useWriter {
            queryBuilder.delete(filters.strippingSearchExtensions(), it)
            invalidateLiveIndex()
        }
    }

    suspend fun delete(id: HexKey): Int =
        pool.useWriter { db ->
            db.execSQL("DELETE FROM event_headers WHERE id = ?", arrayOf(id))
            val changes = db.changes()
            if (changes > 0) invalidateLiveIndex()
            changes
        }

    /** In batches, each its own transaction, so writes go on in between: a first sweep can be of millions. */
    suspend fun deleteExpiredEvents() {
        do {
            val deleted =
                pool.useWriter { db ->
                    expirationModule.deleteExpiredBatch(db).also { if (it > 0) invalidateLiveIndex() }
                }
        } while (deleted >= ExpirationModule.SWEEP_BATCH)
    }

    /**
     * [snapshotIdsForNegentropy] sealed, with the rows inserted straight into the storage
     * (STORE-N02): no list of `(created_at, id)` objects beside it. Null past [maxEntries]; for
     * the full set that is remembered until something is deleted ([overCap]).
     */
    suspend fun sealedNegentropyStorage(
        filters: List<Filter>,
        maxEntries: Int,
    ): IStorage? {
        val fullSet = filters.size == 1 && filters[0].isEmpty()
        if (fullSet && isKnownOverCap(maxEntries)) return null
        val generation = removalGeneration
        val storage = PrefixSumStorageVector()
        // Nothing on this path suspends, so a build whose session ended would read every row.
        val job = currentCoroutineContext()[Job]
        var seen = 0
        val rows =
            pool.useReader {
                queryBuilder.snapshotIdsForNegentropy(filters.strippingSearchExtensions(), it, maxEntries) { createdAt, id ->
                    if (seen++ % IEventStore.NEGENTROPY_PROGRESS_EVERY == 0) job?.ensureActive()
                    storage.insert(createdAt, id)
                }
            }
        if (rows > maxEntries) {
            if (fullSet) overCap = OverCap(generation, maxEntries)
            return null
        }
        storage.seal()
        return storage
    }

    /**
     * Sealed live-index snapshot of the FULL stored set for NIP-77, or
     * `null` when the live index is off (strategy default) or the set
     * exceeds [maxEntries] — callers fall back to the scan path either
     * way. The first call after boot or an invalidation rebuilds the
     * index ([rebuildLiveIndex]); after that, the write paths keep it
     * current and this is a cached-snapshot lookup.
     */
    suspend fun liveNegentropySnapshot(maxEntries: Int): IStorage? {
        val index = liveNegentropyIndex ?: return null
        if (!index.isPopulated()) {
            // A corpus over the serve cap can never produce a snapshot (callers answer
            // NEG-ERR from the scan path instead), and inserts only grow it: no rescan
            // until something is deleted.
            if (isKnownOverCap(maxEntries)) return null
            rebuildMutex.withLock {
                if (!index.isPopulated() && !isKnownOverCap(maxEntries)) rebuildLiveIndex(index, maxEntries)
            }
        }
        return index.sealedSnapshot(maxEntries)
    }

    /**
     * Rebuilds [index] from one scan on a READER, so ingest keeps committing meanwhile: the scan
     * used to run under the writer mutex, holding every publish for as long as it took to read up
     * to `maxEntries + 1` rows. Every commit from just before the scan's snapshot on is logged
     * ([rebuildLog]) and replayed onto the scan under the writer, in commit order; replaying one
     * the snapshot already holds is a no-op (inserts and removals of one id are idempotent), so the
     * result is exact. A removal it could not itemize meanwhile drops the rebuild; the next
     * NEG-OPEN tries again.
     *
     * The scan is capped at maxEntries + 1: building, and then maintaining, a full index for a
     * corpus over the serve cap would cost heap and write-path work for zero benefit. That
     * leaves it unpopulated, and ingest delta-free (see [newDeltaOrNull]).
     */
    private suspend fun rebuildLiveIndex(
        index: LiveNegentropyIndex,
        maxEntries: Int,
    ) {
        // The scan never suspends: it checks its coroutine as it goes, so a cancelled NEG-OPEN stops it.
        val job = currentCoroutineContext()[Job]
        val generation =
            pool.useWriter {
                rebuildLog = ArrayList()
                rebuildPoisoned = false
                removalGeneration
            }
        try {
            liveIndexScans++
            job?.ensureActive()
            val scan = pool.useReader { db -> queryBuilder.snapshotIdsForNegentropy(listOf(Filter()), db, maxEntries) { job?.ensureActive() } }
            pool.useWriter {
                val log = rebuildLog
                rebuildLog = null
                if (scan.size > maxEntries) {
                    overCap = OverCap(generation, maxEntries)
                } else if (log != null && !rebuildPoisoned && log.none { it.invalidateAll }) {
                    index.rebuild(scan, maxEntries)
                    log.forEach { applyTo(index, it) }
                    liveIndexReplayed += log.size
                }
            }
        } finally {
            if (rebuildLog != null) withContext(NonCancellable) { pool.useWriter { rebuildLog = null } }
        }
    }

    /**
     * Wipe and rebuild the NIP-50 full-text search index for every
     * stored event. See [IEventStore.reindexFullTextSearch] for when to
     * call this. The whole rebuild runs in a single write transaction so
     * the WAL append + sync cost is paid once.
     */
    suspend fun reindexFullTextSearch() =
        pool.useWriter { db ->
            db.transaction {
                fullTextSearchModule.reindexAll(db)
            }
        }

    /**
     * One batch of a resumable FTS rebuild. See
     * [IEventStore.reindexFullTextSearch]. The opaque cursor is the last
     * `row_id` processed; `null` (or an unparseable value) starts from
     * the beginning. Each batch is its own write transaction.
     */
    suspend fun reindexFullTextSearch(
        resumeFrom: String?,
        batchSize: Int,
    ): FtsReindexProgress =
        pool.useWriter { db ->
            db.transaction {
                fullTextSearchModule.reindexBatch(db, resumeFrom?.toLongOrNull() ?: 0L, batchSize)
            }
        }

    /** One that was never used stays unopened: opening it here could create the file, or upgrade it. */
    fun close() {
        closed = true
        if (lazyPool.isInitialized()) pool.close()
    }
}
