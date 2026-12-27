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
import androidx.sqlite.SQLiteStatement

/**
 * A [SQLiteConnection] decorator that keeps every prepared statement and
 * hands the same handle back on the next [prepare] of the same SQL. The
 * event-ingest hot path prepares the identical INSERT statements once per
 * event; sqlite3_prepare is pure overhead the second time around.
 *
 * Callers keep their idiomatic `prepare(sql).use { … }` blocks untouched:
 * the statement wrapper turns `close()` into a return-to-cache no-op (the
 * real reset + clearBindings happens on the next checkout). Statements are
 * only truly finalized when the connection itself closes.
 *
 * Each SQL string caches a small **pool** of handles rather than a single
 * one, so overlapping checkouts of the *same* SQL all reuse cached handles.
 * A single-handle cache falls back to an uncached prepare for every one past
 * the first.
 *
 * Constraints, by design of the call sites:
 *  - **Not thread-safe** — same contract as the underlying connection,
 *    which the pool already serializes (single writer under a mutex; each
 *    reader held by one coroutine at a time).
 */
class StatementCachingConnection(
    private val delegate: SQLiteConnection,
    /**
     * Ceiling on retained statements across all SQL strings. Query SQL
     * embeds one `?` per filter element, so shape variety is
     * client-controlled — without a cap a long-lived relay connection would
     * accumulate native handles without bound. Once full, a new SQL string
     * (or an extra concurrent copy of a cached one) evicts the least
     * recently used SQL with no checked-out handle, and prepares uncached
     * only when every cached handle is in use. 512
     * covers the write path's fixed set and the recurring filter shapes.
     */
    private val maxCachedStatements: Int = 512,
) : SQLiteConnection by delegate {
    // One reusable pool per SQL string. Several entries of the same pool may
    // be checked out simultaneously; a `prepare` reuses the
    // first free entry, grows the pool while under the global cap (evicting
    // idle SQL to get there), and only then falls back to an uncached
    // statement. Iteration order is recency: a hit moves its SQL to the end,
    // so the first entries are the least recently used.
    private val cache = LinkedHashMap<String, ArrayList<CachedStatement>>()
    private var cachedCount = 0

    /** The SQL of every cached handle: what they hold natively grows with it, to ~100 MB at [maxCachedStatements] of the longest. */
    private var cachedChars = 0

    override fun prepare(sql: String): SQLiteStatement {
        // One `?` per id: a client that varies their number would keep hundreds of MB of these prepared.
        if (sql.length > MAX_CACHED_SQL) return delegate.prepare(sql)
        val pool = cache.remove(sql)
        if (pool != null) {
            cache[sql] = pool
            for (i in pool.indices) {
                val stmt = pool[i]
                if (!stmt.checkedOut) {
                    stmt.checkedOut = true
                    return stmt
                }
            }
            // Every pooled handle for this SQL is in use — grow if the global
            // budget allows, else serve an uncached statement.
            if (!makeRoom(keep = sql)) return delegate.prepare(sql)
            return CachedStatement(delegate.prepare(sql)).also {
                it.checkedOut = true
                pool.add(it)
                cachedCount++
                cachedChars += sql.length
            }
        }
        if (!makeRoom(keep = sql)) return delegate.prepare(sql)
        return CachedStatement(delegate.prepare(sql)).also {
            it.checkedOut = true
            cache[sql] = arrayListOf(it)
            cachedCount++
            cachedChars += sql.length
        }
    }

    /**
     * Frees one slot under [maxCachedStatements] by finalizing the least
     * recently used SQL whose handles are all idle. Returns false when the
     * cache is full of checked-out handles (or [keep]'s own).
     */
    private fun makeRoom(keep: String): Boolean {
        if (hasRoom(keep)) return true
        val iterator = cache.entries.iterator()
        while (iterator.hasNext()) {
            val (sql, pool) = iterator.next()
            if (sql == keep || pool.any { it.checkedOut }) continue
            pool.forEach { val _ = runCatching { it.finalizeStatement() } }
            cachedCount -= pool.size
            cachedChars -= pool.size * sql.length
            iterator.remove()
            if (hasRoom(keep)) return true
        }
        return false
    }

    private fun hasRoom(sql: String) = cachedCount < maxCachedStatements && cachedChars + sql.length <= MAX_CACHED_CHARS

    override fun close() {
        cache.values.forEach { pool -> pool.forEach { val _ = runCatching { it.finalizeStatement() } } }
        cache.clear()
        cachedCount = 0
        cachedChars = 0
        delegate.close()
    }

    private companion object {
        /** Longer SQL is prepared each time: ~1,500 values, whose own work outweighs it. */
        const val MAX_CACHED_SQL = 4_096

        /** Of every cached handle together. */
        const val MAX_CACHED_CHARS = 256 * 1024
    }

    private class CachedStatement(
        private val delegate: SQLiteStatement,
    ) : SQLiteStatement by delegate {
        var checkedOut = false

        /**
         * Return to cache. The real handle stays prepared, but must be
         * reset *now*: an un-reset statement keeps its cursor (and its
         * table read locks) open, which turns a later `DELETE`/`DROP` on
         * the same connection into `SQLITE_LOCKED: database table is
         * locked`.
         */
        override fun close() {
            val _ = runCatching { delegate.reset() }
            // Now rather than on reuse, so idle statements don't hold on to the text they were given.
            val _ = runCatching { delegate.clearBindings() }
            checkedOut = false
        }

        // Not named `finalize`: a no-arg `finalize()` is treated by the JVM as
        // Object.finalize(), so the GC would call it and double-close the
        // native handle after our explicit close(). This is only ever invoked
        // explicitly from the connection's close().
        fun finalizeStatement() = delegate.close()
    }
}
