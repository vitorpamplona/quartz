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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Room-style connection pool for an `androidx.sqlite` database.
 *
 * `androidx.sqlite.SQLiteConnection` is not thread-safe (same contract as
 * `sqlite3*` in the C API): a single connection may only be used by one
 * thread at a time. Two coroutines hitting the same connection in parallel
 * race on `BEGIN IMMEDIATE` and prepared-statement state, which surfaces
 * as `SQLITE_ERROR: cannot start a transaction within a transaction` or
 * `SQLITE_MISUSE`.
 *
 * The pool mirrors what Room does:
 *
 *  - **One writer connection**, guarded by a coroutine [Mutex]. SQLite
 *    only allows a single writer at the file level anyway, so serialising
 *    writes here costs nothing — it just queues callers cooperatively
 *    instead of crashing them.
 *  - **N reader connections**, one per permit of a [Semaphore]. Under WAL (`PRAGMA journal_mode = WAL`) readers run
 *    in parallel with the writer and with each other.
 *
 * For in-memory databases (`dbName == null`) every fresh `:memory:`
 * connection opens a *separate* database, so the pool degrades to a
 * single-connection mode where readers also acquire the writer mutex.
 * That still fixes the parallel-insert crash; it just sacrifices reader
 * concurrency for an in-memory store.
 *
 * Lifecycle:
 *  1. `init` opens the writer, runs [onConfigure] on it, then [onMigrate]
 *     so schema exists before any reader sees the file.
 *  2. Readers are opened next and each gets [onConfigure] (PRAGMAs are
 *     per-connection in SQLite — `journal_mode=WAL` is the only
 *     database-wide one; subsequent connections inherit it).
 *  3. [close] waits for the running blocks and closes every connection.
 *
 * Reentrancy: [Mutex] is **not** reentrant — calling [useWriter] (or, on
 * an in-memory DB, [useReader]) from inside an already-acquired
 * [useWriter] block deadlocks. Module logic that runs under [useWriter]
 * (e.g. `innerInsertEvent`) must operate on the `SQLiteConnection`
 * handed to its block; it must not re-enter the pool.
 */
@OptIn(ExperimentalAtomicApi::class)
class SQLiteConnectionPool(
    val driver: SQLiteDriver,
    val dbName: String?,
    val numReaders: Int = 4,
    val onConfigure: (SQLiteConnection) -> Unit = {},
    val onMigrate: (SQLiteConnection) -> Unit = {},
) : AutoCloseable {
    private val isInMemory = dbName == null

    private val closed = AtomicBoolean(false)

    private val writerMutex = Mutex()
    val writer: SQLiteConnection

    private val readers: List<SQLiteConnection>

    /**
     * Callers wait for a permit, never for the channel, which only holds the connections no one is
     * using. A `receive()` cancelled in the instant it is handed a connection drops it: every such
     * cancel took a reader out of the pool for good, and after [numReaders] of them (a relay
     * cancels a REQ each time a client closes one) no read ever ran again. A semaphore takes the
     * permit back.
     */
    private val readerPermits = Semaphore(numReaders.coerceAtLeast(1))
    private val idleReaders: Channel<SQLiteConnection>?

    init {
        // The writer replays the same INSERT statements for every event —
        // cache its prepared statements so sqlite3_prepare is paid once per
        // SQL string instead of once per row. (Migrations run through the
        // same wrapper; DDL statements just cache and stay unused.)
        writer = StatementCachingConnection(openConnection())
        try {
            onMigrate(writer)
        } catch (e: Throwable) {
            // Whoever asks for the store next opens it again, and this connection is no one's.
            val _ = runCatching { writer.close() }
            throw e
        }

        if (isInMemory) {
            readers = emptyList()
            idleReaders = null
        } else {
            // Readers replay the same filter shapes all day (feeds, threads,
            // profile hydrations) — caching their prepared statements pays
            // the parse/plan cost once per shape per connection.
            val opened = ArrayList<SQLiteConnection>(numReaders)
            try {
                repeat(numReaders) { opened.add(StatementCachingConnection(openConnection())) }
            } catch (e: Throwable) {
                (opened + writer).forEach { val _ = runCatching { it.close() } }
                throw e
            }
            readers = opened
            idleReaders = Channel(numReaders)
            readers.forEach { idleReaders.trySend(it) }
        }
    }

    private fun openConnection(): SQLiteConnection {
        val db = driver.open(dbName ?: ":memory:")
        try {
            onConfigure(db)
        } catch (e: Throwable) {
            val _ = runCatching { db.close() }
            throw e
        }
        return db
    }

    /**
     * Acquire the writer connection for the duration of [block]. Other
     * writers (and, in the in-memory single-connection mode, readers)
     * suspend until the lock is released. Cancellation-aware via the
     * coroutine [Mutex].
     */
    suspend fun <T> useWriter(block: (SQLiteConnection) -> T): T =
        writerMutex.withLock {
            running {
                val result = block(writer)
                resetWalIfLarge()
                result
            }
        }

    // Under the writer mutex, like the writer itself.
    private var writesSinceCheck = 0
    private var changesAtCheck = 0L
    private var resetAtPages = 0L

    /** Lowered by tests, so they need not write hundreds of MB. */
    internal var walResetBytes = WAL_RESET_BYTES

    /**
     * Empties a large write-ahead log. SQLite's own checkpoints copy the log into the database but
     * can only start it over at a moment with no reader on it, and never wait for one: with reads
     * always running, that moment never came, the log grew without bound (4.4 GB in 20 s of a
     * stress run) and every read got slower looking pages up in it. Past [walResetBytes] this
     * holds the writer until the reads running now are done, at most [WAL_RESET_WAIT_MS]. Reads
     * that start meanwhile go to the database file and don't prolong the wait. If a longer read
     * is in the way, the next try waits for the log to grow by as much again.
     *
     * The write has already committed: a failure here must not report it as failed.
     */
    private fun resetWalIfLarge() {
        if (isInMemory) return
        try {
            val changes = writer.queryLong("SELECT total_changes()")
            writesSinceCheck++
            if (writesSinceCheck < WAL_CHECK_WRITES && changes - changesAtCheck < WAL_CHECK_CHANGES) return
            writesSinceCheck = 0
            changesAtCheck = changes
            // One row: busy, pages in the log, pages already copied. -1 when not in WAL mode.
            val pages = writer.queryLong("PRAGMA wal_checkpoint(PASSIVE)", column = 1)
            val limit = walResetBytes / pageSize
            // It started over by itself since a reset that didn't get through.
            if (pages < limit) resetAtPages = 0L
            if (pages < maxOf(limit, resetAtPages)) return
            val timeout = writer.queryLong("PRAGMA busy_timeout")
            writer.execSQL("PRAGMA busy_timeout = $WAL_RESET_WAIT_MS")
            try {
                val busy = writer.queryLong("PRAGMA wal_checkpoint(RESTART)") != 0L
                resetAtPages = if (busy) pages + limit else 0L
            } finally {
                writer.execSQL("PRAGMA busy_timeout = $timeout")
            }
        } catch (e: SQLiteException) {
            Log.w("SQLiteConnectionPool", "Could not checkpoint the write-ahead log", e)
        }
    }

    private val pageSize by lazy { writer.queryLong("PRAGMA page_size").coerceAtLeast(512) }

    private fun SQLiteConnection.queryLong(
        sql: String,
        column: Int = 0,
    ): Long = prepare(sql).use { if (it.step()) it.getLong(column) else 0L }

    /**
     * Acquire any free reader connection for [block]. With a file-backed
     * DB up to [numReaders] readers run in parallel with the writer
     * (WAL). With an in-memory DB this falls back to the writer mutex
     * because each `:memory:` connection would be a separate database.
     *
     * A cancelled caller stops at the next row its [block] reads ([CancellableConnection]).
     */
    suspend fun <T> useReader(block: (SQLiteConnection) -> T): T {
        val job = currentCoroutineContext()[Job]

        fun read(conn: SQLiteConnection) = block(if (job == null) conn else CancellableConnection(conn, job))
        val idle =
            idleReaders
                ?: return writerMutex.withLock { running { read(writer) } }
        return readerPermits.withPermit {
            running {
                // A permit means a connection is idle: each one goes back before its permit does.
                val conn = idle.tryReceive().getOrThrow()
                try {
                    read(conn)
                } finally {
                    idle.trySend(conn)
                }
            }
        }
    }

    /** Blocks on a connection right now, for [close] to wait for. */
    private val runningBlocks = AtomicInt(0)

    /** Counted before [closed] is read, as [close] sets it before it reads the count: one of the two sees the other. */
    private inline fun <T> running(block: () -> T): T {
        val _ = runningBlocks.fetchAndAdd(1)
        try {
            check(!closed.load()) { "The event store is closed" }
            return block()
        } finally {
            val _ = runningBlocks.fetchAndAdd(-1)
        }
    }

    internal companion object {
        /**
         * The write-ahead log is emptied past this size. Emptied at 64 MB, writes under constant
         * reads were 25% slower (the same pages copied more often); at 256 MB they cost the same
         * as never emptying it, and reads were no slower than at 64.
         */
        private const val WAL_RESET_BYTES = 256L * 1024 * 1024

        /** What an emptied log may keep on disk, for `PRAGMA journal_size_limit`. */
        internal const val WAL_KEPT_BYTES = 64L * 1024 * 1024

        /** How long a writer may wait for running reads to leave the log. */
        private const val WAL_RESET_WAIT_MS = 250

        /** The log's size is looked at after this many writes, or this many changed rows. */
        private const val WAL_CHECK_WRITES = 64
        private const val WAL_CHECK_CHANGES = 2_000
    }

    /**
     * Waits for the running blocks, then closes every connection. Callers still in line fail with
     * "The event store is closed". Not from inside a block (a query's callback): it would wait for itself.
     */
    override fun close() {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return

        // A block may still be running on another thread (e.g. the relay's deferred-FTS catch-up
        // worker, whose scope is cancelled but whose current batch is mid-flight): closing a
        // `sqlite3*` out from under sqlite3_prepare corrupts the native heap and SIGSEGVs instead
        // of throwing. Spinning is safe: blocks are synchronous, and this only runs at shutdown.
        //
        // It waits for blocks, not for the mutex and the permits: those are handed to the next
        // caller in line before it runs, and one whose dispatcher is this very thread never would.
        while (runningBlocks.load() > 0) {
            // One that starts now fails in [running].
        }
        (readers + writer).forEach { val _ = runCatching { it.close() } }
    }
}
