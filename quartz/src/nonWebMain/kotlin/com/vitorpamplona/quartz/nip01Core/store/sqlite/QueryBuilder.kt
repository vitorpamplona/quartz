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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Kind
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip01Core.store.RawEvent
import com.vitorpamplona.quartz.nip01Core.store.sqlite.sql.WhereClauseBuilder
import com.vitorpamplona.quartz.nip01Core.store.sqlite.sql.where
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.EventFactory

class QueryBuilder(
    val fts: FullTextSearchModule,
    val hasher: (db: SQLiteConnection) -> TagNameValueHasher,
    val indexStrategy: IndexingStrategy,
) {
    // ------------
    // Main methods
    // ------------
    fun <T : Event> query(
        filter: Filter,
        db: SQLiteConnection,
    ): List<T> = db.runQuery(toSql(filter, hasher(db)))

    fun <T : Event> query(
        filter: Filter,
        db: SQLiteConnection,
        onEach: (T) -> Unit,
    ) {
        db.runQuery(toSql(filter, hasher(db)), onEach)
    }

    fun <T : Event> query(
        filters: List<Filter>,
        db: SQLiteConnection,
    ): List<T> =
        if (filters.size == 1) {
            query(filters[0], db)
        } else {
            db.runQuery(toSql(filters, hasher(db)))
        }

    fun <T : Event> query(
        filters: List<Filter>,
        db: SQLiteConnection,
        onEach: (T) -> Unit,
    ) {
        if (filters.size == 1) {
            query(filters[0], db, onEach)
        } else {
            db.runQuery(toSql(filters, hasher(db)), onEach)
        }
    }

    // ---------------------------
    // Raw methods for performance
    // ---------------------------
    fun rawQuery(
        filter: Filter,
        db: SQLiteConnection,
    ): List<RawEvent> = db.runRawQuery(toSql(filter, hasher(db)))

    fun rawQuery(
        filter: Filter,
        db: SQLiteConnection,
        onEach: (RawEvent) -> Unit,
    ) {
        db.runRawQuery(toSql(filter, hasher(db)), onEach)
    }

    fun rawQuery(
        filters: List<Filter>,
        db: SQLiteConnection,
    ): List<RawEvent> =
        if (filters.size == 1) {
            rawQuery(filters[0], db)
        } else {
            db.runRawQuery(toSql(filters, hasher(db)))
        }

    fun rawQuery(
        filters: List<Filter>,
        db: SQLiteConnection,
        onEach: (RawEvent) -> Unit,
    ) {
        if (filters.size == 1) {
            rawQuery(filters[0], db, onEach)
        } else {
            db.runRawQuery(toSql(filters, hasher(db)), onEach)
        }
    }

    // -----------
    // Debug Tools
    // -----------
    fun planQuery(
        filter: Filter,
        hasher: TagNameValueHasher,
        db: SQLiteConnection,
    ): String {
        val query = toSql(filter, hasher)
        return db.explainQuery(query.sql, query.args.toTypedArray())
    }

    fun planQuery(
        filters: List<Filter>,
        hasher: TagNameValueHasher,
        db: SQLiteConnection,
    ): String {
        val query = toSql(filters, hasher)
        return db.explainQuery(query.sql, query.args.toTypedArray())
    }

    fun toSql(
        filter: Filter,
        hasher: TagNameValueHasher,
    ): QuerySpec {
        if (filter.matchesNothing()) return QuerySpec(makeMatchesNothingQuery())

        val newFilter = filter.toFilterWithDTags()

        // With FTS off there is no event_fts table to MATCH against, so a
        // search term can never be satisfied — the filter matches nothing.
        if (searchDisabledMatchesNothing(newFilter.search)) {
            return QuerySpec(makeMatchesNothingQuery())
        }

        if (newFilter.isSimpleQuery()) {
            return makeSimpleQuery(
                project = true,
                ids = newFilter.ids,
                authors = newFilter.authors,
                kinds = newFilter.kinds,
                dTags = newFilter.dTags,
                since = newFilter.since,
                until = newFilter.until,
                limit = newFilter.limit,
            )
        }

        if (newFilter.isSimpleSearch()) {
            return makeSimpleSearch(
                search = newFilter.search!!,
                ids = newFilter.ids,
                authors = newFilter.authors,
                kinds = newFilter.kinds,
                dTags = newFilter.dTags,
                since = newFilter.since,
                until = newFilter.until,
                limit = newFilter.limit,
            )
        }

        // A search term that survived the simple-search branch above always
        // combines with tags here (search + #t etc.). NIP-50 still orders by
        // relevance, so carry the FTS rank through the subquery and out.
        val rankSearch = hasSearchTerm(newFilter.search)
        val rowIdSubqueries = prepareRowIDSubQueries(filter, hasher, projectRank = rankSearch)

        return if (rowIdSubqueries == null) {
            QuerySpec(makeEverythingQuery())
        } else {
            QuerySpec(
                makeQueryIn(rowIdSubqueries.sql, orderByRank = rankSearch),
                rowIdSubqueries.args,
            )
        }
    }

    fun toSql(
        filters: List<Filter>,
        hasher: TagNameValueHasher,
    ): QuerySpec {
        if (filters.size == 1) return toSql(filters.first(), hasher)

        // A multi-filter search REQ (e.g. the client's search-across-kinds,
        // all filters sharing one term) must still be NIP-50 relevance-ordered.
        // Only when EVERY branch is a search branch (and FTS is on, so each has
        // a rank column) — a non-search branch has no defined relevance, so a
        // mixed REQ falls back to created_at.
        val rankSearch = fts.enabled && filters.all { hasSearchTerm(it.search) }
        val rowIdSubqueries = if (filters.any(::matchesEverything)) null else unionSubqueriesIfNeeded(filters, hasher, projectRank = rankSearch)

        return if (rowIdSubqueries == null) {
            QuerySpec(
                makeEverythingQuery(),
                emptyList(),
            )
        } else {
            QuerySpec(
                makeQueryIn(rowIdSubqueries.sql, orderByRank = rankSearch),
                rowIdSubqueries.args,
            )
        }
    }

    // -----------------------------------------------------------------
    // NIP-77 negentropy snapshot path
    //
    // Projects only (id, created_at) — no content/tags/sig decode —
    // so the relay can build a StorageVector without materialising
    // full Event objects. ~40 B/entry instead of ~1 KB/entry.
    // No ORDER BY: negentropy's seal() re-sorts. No limit injection:
    // the per-session cap is enforced upstream as a count check.
    // -----------------------------------------------------------------
    fun snapshotIdsForNegentropy(
        filters: List<Filter>,
        db: SQLiteConnection,
        maxEntries: Int? = null,
        onProgress: ((collected: Int) -> Unit)? = null,
    ): List<IdAndTime> {
        val inner =
            if (filters.size == 1) {
                toSnapshotIdsSql(filters.first(), hasher(db))
            } else {
                toSnapshotIdsSql(filters, hasher(db))
            }
        // Safety cap: wrap with `LIMIT maxEntries + 1` so we can
        // detect overflow without scanning beyond the cap. The +1
        // sentinel lets the caller distinguish "exactly capped" from
        // "too many to fit". Matches strfry's `maxSyncEvents` guard.
        val query =
            if (maxEntries != null) {
                QuerySpec(
                    "SELECT id, created_at FROM (${inner.sql}) LIMIT ${maxEntries + 1}",
                    inner.args,
                )
            } else {
                inner
            }
        return db.runIdAndTimeQuery(query, onProgress)
    }

    /**
     * [snapshotIdsForNegentropy] handing each `(created_at, id)` to [onEach] instead of collecting
     * them, for a caller that builds its storage straight from the rows. Returns how many there
     * were: up to `maxEntries + 1`, the overflow sentinel.
     */
    fun snapshotIdsForNegentropy(
        filters: List<Filter>,
        db: SQLiteConnection,
        maxEntries: Int,
        onEach: (createdAt: Long, id: String) -> Unit,
    ): Int {
        val inner =
            if (filters.size == 1) {
                toSnapshotIdsSql(filters.first(), hasher(db))
            } else {
                toSnapshotIdsSql(filters, hasher(db))
            }
        val sql = if (maxEntries < Int.MAX_VALUE) "SELECT id, created_at FROM (${inner.sql}) LIMIT ${maxEntries + 1}" else inner.sql
        return db.prepare(sql).use { stmt ->
            inner.args.forEachIndexed { index, arg -> stmt.bindText(index + 1, arg) }
            var count = 0
            while (stmt.step()) {
                onEach(stmt.getLong(1), stmt.getText(0))
                count++
            }
            count
        }
    }

    private fun toSnapshotIdsSql(
        filter: Filter,
        hasher: TagNameValueHasher,
    ): QuerySpec {
        val newFilter = filter.toFilterWithDTags()

        // With FTS off a search term can never be satisfied — no matches.
        if (searchDisabledMatchesNothing(newFilter.search)) {
            return QuerySpec("SELECT id, created_at FROM event_headers WHERE 0")
        }

        // Simple path — no tag joins, no FTS — collapses to a single
        // SELECT against event_headers.
        if (newFilter.isSimpleQuery()) {
            return makeSimpleIdsQuery(
                ids = newFilter.ids,
                authors = newFilter.authors,
                kinds = newFilter.kinds,
                dTags = newFilter.dTags,
                since = newFilter.since,
                until = newFilter.until,
                limit = newFilter.limit,
            )
        }

        // Search path — FTS join. Project id+created_at off
        // event_headers via the FTS row_id linkage.
        if (newFilter.isSimpleSearch()) {
            return makeSimpleIdsSearch(
                search = newFilter.search!!,
                ids = newFilter.ids,
                authors = newFilter.authors,
                kinds = newFilter.kinds,
                dTags = newFilter.dTags,
                since = newFilter.since,
                until = newFilter.until,
                limit = newFilter.limit,
            )
        }

        // Tag-join path — reuse the existing row_id subquery and
        // join back to event_headers for the projection.
        val rowIdSubquery = prepareRowIDSubQueries(filter, hasher)
        return if (rowIdSubquery == null) {
            QuerySpec("SELECT id, created_at FROM event_headers")
        } else {
            QuerySpec(
                """
                SELECT event_headers.id, event_headers.created_at FROM event_headers
                INNER JOIN (
                    ${rowIdSubquery.sql}
                ) AS filtered
                ON event_headers.row_id = filtered.row_id
                """.trimIndent(),
                rowIdSubquery.args,
            )
        }
    }

    private fun toSnapshotIdsSql(
        filters: List<Filter>,
        hasher: TagNameValueHasher,
    ): QuerySpec {
        val rowIdSubqueries = if (filters.any(::matchesEverything)) null else unionSubqueriesIfNeeded(filters, hasher)
        return if (rowIdSubqueries == null) {
            QuerySpec("SELECT id, created_at FROM event_headers")
        } else {
            QuerySpec(
                """
                SELECT DISTINCT event_headers.id, event_headers.created_at FROM event_headers
                INNER JOIN (
                    ${rowIdSubqueries.sql}
                ) AS filtered
                ON event_headers.row_id = filtered.row_id
                """.trimIndent(),
                rowIdSubqueries.args,
            )
        }
    }

    private fun makeSimpleIdsQuery(
        ids: List<HexKey>? = null,
        authors: List<HexKey>? = null,
        kinds: List<Kind>? = null,
        dTags: List<String>? = null,
        since: Long? = null,
        until: Long? = null,
        limit: Int? = null,
    ): QuerySpec {
        val clause =
            where {
                ids?.let { equalsOrIn("id", it) }
                kinds?.let { equalsOrIn("kind", it) }
                if (mustListKinds(ids, authors, kinds, dTags, since, until, limit)) {
                    raw("kind IN ($STORED_KINDS)")
                }
                authors?.let { equalsOrIn("pubkey", it) }
                dTags?.let { equalsOrIn("d_tag", it) }
                since?.let { greaterThanOrEquals("created_at", it) }
                until?.let { lessThanOrEquals("created_at", it) }
                if (dTags != null && kinds != null) {
                    if (kinds.all { it.isAddressable() }) {
                        raw("(kind >= 30000 AND kind < 40000)")
                    }
                }
                addressableKinds(ids, kinds, dTags)
            }

        val sql =
            buildString {
                append("SELECT id, created_at FROM event_headers")
                append(headerIndexPin(ids, authors, kinds, dTags, since, until, limit))
                if (clause.conditions.isNotEmpty()) {
                    append("\nWHERE ")
                    append(clause.conditions)
                }
                // Negentropy honors filter `limit` like REQ does
                // (matches strfry's NostrFilterGroup behaviour).
                // ORDER BY is required for LIMIT to be meaningful.
                if (limit != null) {
                    append("\nORDER BY created_at DESC")
                    if (indexStrategy.useAndIndexIdOnOrderBy) {
                        append(", id ASC")
                    }
                    append("\nLIMIT ")
                    append(limit.coerceAtLeast(0))
                }
            }

        return QuerySpec(sql, clause.args)
    }

    private fun makeSimpleIdsSearch(
        search: String,
        ids: List<HexKey>? = null,
        authors: List<HexKey>? = null,
        kinds: List<Kind>? = null,
        dTags: List<String>? = null,
        since: Long? = null,
        until: Long? = null,
        limit: Int? = null,
    ): QuerySpec {
        val clause =
            where {
                ids?.let { equalsOrIn("event_headers.id", it) }
                match(fts.tableName, FtsQuery.of(search))
                kinds?.let { equalsOrIn("event_headers.kind", it) }
                authors?.let { equalsOrIn("event_headers.pubkey", it) }
                dTags?.let { equalsOrIn("event_headers.d_tag", it) }
                since?.let { greaterThanOrEquals("event_headers.created_at", it) }
                until?.let { lessThanOrEquals("event_headers.created_at", it) }
                if (dTags != null && kinds != null) {
                    if (kinds.all { it.isAddressable() }) {
                        raw("(event_headers.kind >= 30000 AND kind < 40000)")
                    }
                }
            }

        val sql =
            buildString {
                append("SELECT event_headers.id, event_headers.created_at FROM ${fts.tableName}")
                append(searchThenHeaders)
                if (clause.conditions.isNotEmpty()) {
                    append("\nWHERE ${clause.conditions}")
                }
                if (limit != null) {
                    append("\nORDER BY event_headers.created_at DESC")
                    if (indexStrategy.useAndIndexIdOnOrderBy) {
                        append(", event_headers.id ASC")
                    }
                    append("\nLIMIT ")
                    append(limit.coerceAtLeast(0))
                }
            }

        return QuerySpec(sql, clause.args)
    }

    private fun SQLiteConnection.runIdAndTimeQuery(
        query: QuerySpec,
        onProgress: ((collected: Int) -> Unit)? = null,
    ): List<IdAndTime> =
        prepare(query.sql).use { stmt ->
            query.args.forEachIndexed { index, arg ->
                stmt.bindText(index + 1, arg)
            }
            val results = ArrayList<IdAndTime>()
            while (stmt.step()) {
                results.add(IdAndTime(stmt.getLong(1), stmt.getText(0)))
                if (onProgress != null && results.size % IEventStore.NEGENTROPY_PROGRESS_EVERY == 0) onProgress(results.size)
            }
            results
        }

    /**
     * True when full-text search is turned off ([FullTextSearchModule.enabled]
     * is `false`) and the filter carries a non-blank `search` term. Such a
     * filter can never be satisfied — there is no `event_fts` table to
     * MATCH — so callers short-circuit to a "matches nothing" query. A
     * blank search imposes no constraint and is left to the normal
     * (non-search) query path, matching the FTS-enabled behaviour.
     */
    private fun searchDisabledMatchesNothing(search: String?): Boolean = !fts.enabled && hasSearchTerm(search)

    /**
     * True when [search] carries a term to MATCH. A blank one (an extensions-only search after
     * [com.vitorpamplona.quartz.nip50Search.strippingSearchExtensions]) is no constraint, so it
     * neither joins `event_fts` nor ranks.
     */
    private fun hasSearchTerm(search: String?): Boolean = search != null && search.isNotBlank()

    private fun makeMatchesNothingQuery() = "SELECT id, pubkey, created_at, kind, tags, content, sig FROM event_headers WHERE 0"

    private fun makeEverythingQuery() = "SELECT id, pubkey, created_at, kind, tags, content, sig FROM event_headers ORDER BY created_at DESC${if (indexStrategy.useAndIndexIdOnOrderBy) ", id ASC" else ""}"

    // [orderByRank] presents the joined result in NIP-50 relevance order: the
    // subquery (built with `projectRank`) exposes the FTS bm25 score as a
    // `rank` column, and `created_at DESC` is only a tie-break. Off, it keeps
    // the default newest-first ordering for every non-search shape.
    //
    // CROSS JOIN is SQLite's "in this order": the picked row ids, then one
    // primary-key seek each. Left to the planner, an index on `created_at` made
    // it walk every stored event in order and test each against the picked ones.
    private fun makeQueryIn(
        rowIdQuery: String,
        orderByRank: Boolean = false,
    ) = """
        SELECT id, pubkey, created_at, kind, tags, content, sig FROM (
            $rowIdQuery
        ) AS filtered
        CROSS JOIN event_headers ON event_headers.row_id = filtered.row_id
        ORDER BY ${if (orderByRank) "filtered.rank, " else ""}created_at DESC${if (indexStrategy.useAndIndexIdOnOrderBy) ", id ASC" else ""}
        """.trimIndent()

    private fun <T : Event> SQLiteConnection.runQuery(query: QuerySpec): List<T> =
        prepare(query.sql).use { stmt ->
            query.args.forEachIndexed { index, arg ->
                stmt.bindText(index + 1, arg)
            }
            val results = ArrayList<T>()
            while (stmt.step()) {
                results.add(stmt.toEvent())
            }
            results
        }

    private fun SQLiteConnection.runRawQuery(query: QuerySpec): List<RawEvent> =
        prepare(query.sql).use { stmt ->
            query.args.forEachIndexed { index, arg ->
                stmt.bindText(index + 1, arg)
            }
            val results = ArrayList<RawEvent>()
            while (stmt.step()) {
                results.add(stmt.toRawEvent())
            }
            results
        }

    private inline fun <T : Event> SQLiteConnection.runQuery(
        query: QuerySpec,
        onEach: (T) -> Unit,
    ) = prepare(query.sql).use { stmt ->
        query.args.forEachIndexed { index, arg ->
            stmt.bindText(index + 1, arg)
        }
        while (stmt.step()) {
            onEach(stmt.toEvent())
        }
    }

    private inline fun SQLiteConnection.runRawQuery(
        query: QuerySpec,
        onEach: (RawEvent) -> Unit,
    ) = prepare(query.sql).use { stmt ->
        query.args.forEachIndexed { index, arg ->
            stmt.bindText(index + 1, arg)
        }
        while (stmt.step()) {
            onEach(stmt.toRawEvent())
        }
    }

    private fun <T : Event> SQLiteStatement.toEvent(): T =
        EventFactory.create<T>(
            getText(0),
            getText(1),
            getLong(2),
            getInt(3),
            OptimizedJsonMapper.fromJsonToTagArray(getText(4)),
            getContent(5),
            getText(6),
        )

    private fun SQLiteStatement.toRawEvent() =
        RawEvent(
            getText(0),
            getText(1),
            getLong(2),
            getInt(3),
            getText(4),
            getContent(5),
            getText(6),
        )

    // --------------
    // Counts
    // -------------
    fun count(
        filter: Filter,
        db: SQLiteConnection,
    ): Int {
        val newFilter = filter.toFilterWithDTags()

        // With FTS off a search term can never be satisfied — count is 0.
        if (searchDisabledMatchesNothing(newFilter.search)) return 0

        if (newFilter.isSimpleQuery()) {
            val sql =
                makeSimpleQuery(
                    project = false,
                    ids = newFilter.ids,
                    authors = newFilter.authors,
                    kinds = newFilter.kinds,
                    dTags = newFilter.dTags,
                    since = newFilter.since,
                    until = newFilter.until,
                    limit = newFilter.limit,
                )
            return db.countIn(sql.sql, sql.args)
        }

        val rowIdSubQuery = prepareRowIDSubQueries(filter, hasher(db))

        return if (rowIdSubQuery == null) {
            db.countEverything()
        } else {
            db.countIn(rowIdSubQuery.sql, rowIdSubQuery.args)
        }
    }

    fun count(
        filters: List<Filter>,
        db: SQLiteConnection,
    ): Int {
        if (filters.any(::matchesEverything)) return db.countEverything()
        val rowIdSubqueries = unionSubqueriesIfNeeded(filters, hasher(db)) ?: return db.countEverything()

        return db.countIn(rowIdSubqueries.sql, rowIdSubqueries.args)
    }

    // -----------------------------------------------------------------
    // Anti-join projections
    //
    // Set-difference over authors — "who is missing an event of kind K"
    // — which the positive-only nostr Filter grammar can't express, so
    // it lives here as a dedicated SELECT rather than going through the
    // filter → SQL path.
    // -----------------------------------------------------------------

    /**
     * Distinct identity authors with at least one stored event that have NO
     * stored event of [kind], as an `EXCEPT` of two sets over `event_headers`:
     * all authors, minus the authors that have a [kind]. Both sides are
     * answered index-only off `query_by_kind_pubkey_created`
     * (kind, pubkey, …) — which is created unconditionally, so this does not
     * depend on the optional pubkey-alone index — and `EXCEPT` diffs them
     * through one temp b-tree. That is ~3× faster than a
     * `DISTINCT … NOT EXISTS` correlated scan, which pays one index seek per
     * distinct author; the gap widens with author cardinality. Order is
     * unspecified (`EXCEPT` returns pubkey-sorted, which callers must not rely
     * on).
     *
     * GiftWraps (kind 1059) are excluded from the "authors" set: their
     * `pubkey` is a random one-time key (the real recipient lives only in
     * `pubkey_owner_hash`), so counting them would return an unbounded set of
     * ephemeral keys that can never own a [kind] event.
     */
    fun authorsMissingKind(
        kind: Int,
        db: SQLiteConnection,
    ): List<HexKey> {
        val sql =
            """
            SELECT DISTINCT pubkey FROM event_headers WHERE kind <> ${GiftWrapEvent.KIND}
            EXCEPT
            SELECT pubkey FROM event_headers WHERE kind = ?
            """.trimIndent()
        return db.prepare(sql).use { stmt ->
            stmt.bindLong(1, kind.toLong())
            val out = ArrayList<HexKey>()
            while (stmt.step()) {
                out.add(stmt.getText(0))
            }
            out
        }
    }

    private fun SQLiteConnection.countEverything() = runCount("SELECT count(*) as count FROM event_headers")

    private fun SQLiteConnection.countIn(
        rowIdQuery: String,
        args: List<String>,
    ) = runCount("SELECT COUNT(*) as count FROM ($rowIdQuery)", args)

    private fun SQLiteConnection.runCount(
        sql: String,
        args: List<String> = emptyList(),
    ): Int =
        prepare(sql).use { stmt ->
            args.forEachIndexed { index, arg ->
                stmt.bindText(index + 1, arg)
            }
            stmt.step()
            stmt.getInt(0)
        }

    // --------------
    // Deletes
    // -------------

    /**
     * Safe-by-default: an empty filter (or a list of only empty filters)
     * deletes nothing and returns 0, so a stray `delete(Filter())` cannot
     * wipe the entire store. This is asymmetric with `query(Filter())`,
     * which intentionally returns every event.
     */
    fun delete(
        filter: Filter,
        db: SQLiteConnection,
    ): Int {
        val rowIdQuery = prepareRowIDSubQueries(filter, hasher(db))

        return if (rowIdQuery == null) {
            0
        } else {
            db.runDelete(rowIdQuery.sql, rowIdQuery.args)
        }
    }

    /** See [delete] for the empty-filter contract. */
    fun delete(
        filters: List<Filter>,
        db: SQLiteConnection,
    ): Int {
        val rowIdSubqueries = unionSubqueriesIfNeeded(filters, hasher(db)) ?: return 0

        return db.runDelete(rowIdSubqueries.sql, rowIdSubqueries.args)
    }

    private fun SQLiteConnection.runDelete(
        sql: String,
        args: List<String> = emptyList(),
    ): Int {
        prepare("DELETE FROM event_headers WHERE row_id IN ($sql)").use { stmt ->
            args.forEachIndexed { index, arg ->
                stmt.bindText(index + 1, arg)
            }
            stmt.step()
        }
        return changes()
    }

    /**
     * The empty filter, which [prepareRowIDSubQueries] answers with no subquery. A blank search is
     * no constraint (STORE-S01), so a filter carrying nothing else is the empty filter too. It
     * matches every row (STORE-F10), so a union holding one matches every row as well (STORE-F07):
     * query, count and negentropy check for it before [unionSubqueriesIfNeeded], which drops the
     * branch. Only a delete reads it as no row, so a stray `{}` can't wipe the store.
     */
    private fun matchesEverything(filter: Filter): Boolean = filter.isEmpty() || (filter.search != null && !hasSearchTerm(filter.search) && filter.copy(search = null).isEmpty())

    // ---------------------------------
    // Prepare unions of all the filters
    // ---------------------------------
    fun unionSubqueriesIfNeeded(
        filters: List<Filter>,
        hasher: TagNameValueHasher,
        // See [prepareRowIDSubQueries]. When set, every branch is a search
        // branch that also projects a `rank` column; the union keeps one row
        // per event with its BEST (min) bm25 score so the caller can present
        // the whole multi-filter search REQ NIP-50-ranked. Callers must only
        // pass true when all filters carry a search term (else a branch has no
        // rank column). Off for count/delete, which stay single-column.
        projectRank: Boolean = false,
    ): QuerySpec? {
        val inner =
            filters.mapNotNull { filter ->
                prepareRowIDSubQueries(filter, hasher, projectRank)
            }

        if (inner.isEmpty()) return null

        if (inner.size == 1) return inner.first()

        return if (projectRank) {
            // UNION ALL keeps every (row_id, rank) so an event matching two
            // branches under different terms isn't dropped before MIN; GROUP BY
            // then dedups by event keeping the best score.
            QuerySpec(
                sql =
                    "SELECT row_id, MIN(rank) as rank FROM (\n            " +
                        inner.joinToString("\n            UNION ALL\n            ") { "SELECT row_id, rank FROM (${it.sql})" } +
                        "\n            ) GROUP BY row_id",
                args = inner.flatMap { it.args },
            )
        } else {
            QuerySpec(
                sql = inner.joinToString("\n            UNION\n            ") { "SELECT row_id FROM (${it.sql})" },
                args = inner.flatMap { it.args },
            )
        }
    }

    /** No longer used here: kept because it is public. */
    sealed class TagNameForQuery {
        class InTags(
            val tagName: String,
        ) : TagNameForQuery()

        class AllTags(
            val tagName: String,
            val tagValueIndex: Int,
        ) : TagNameForQuery()
    }

    // ----------------------------
    // Inner row id selections
    // ----------------------------
    fun prepareRowIDSubQueries(
        filter: Filter,
        hasher: TagNameValueHasher,
        // When set on a search filter, the subquery also projects the FTS
        // bm25 score as a `rank` column and orders its own LIMIT by relevance,
        // so the caller ([makeQueryIn] with `orderByRank`) can present results
        // NIP-50-ranked. Off (the default) for count/delete/union/negentropy,
        // which never expose a second column (a two-column subquery breaks
        // `row_id IN (…)`) and don't rank.
        projectRank: Boolean = false,
    ): QuerySpec? {
        if (matchesEverything(filter)) return null

        // STORE-F11: an empty list (`{"#t":[]}`) can't be satisfied. The rank column keeps the
        // branch the same shape as the search branches it may be united with.
        if (filter.matchesNothing()) {
            return QuerySpec("SELECT event_headers.row_id as row_id${if (projectRank) ", 0 as rank" else ""} FROM event_headers WHERE 0")
        }

        // With FTS off there is no event_fts table to MATCH/JOIN against.
        // A non-blank search can never match, so this filter contributes
        // no row ids (returns an empty branch to any UNION/COUNT/DELETE);
        // a blank search imposes no constraint and is simply dropped below.
        if (searchDisabledMatchesNothing(filter.search)) {
            return QuerySpec("SELECT event_headers.row_id as row_id FROM event_headers WHERE 0")
        }

        // A blank search (what an extensions-only search strips to) imposes no
        // constraint (STORE-S01), and the MATCH below is skipped for it, so the
        // FTS join must be skipped too: joined, it alone restricted the branch
        // to FTS-indexed kinds and a `#e` + `include:spam` REQ lost every reaction.
        val mustJoinSearch = fts.enabled && hasSearchTerm(filter.search)

        // Only emit the rank column when there is actually an FTS join to take
        // it from; a `projectRank` request on a tag-only filter is ignored.
        val emitRank = projectRank && mustJoinSearch

        val nonDTagsIn = filter.tags?.filter { it.key != "d" } ?: emptyMap()

        // No values is no constraint here: an event carries every one of zero values.
        val nonDTagsAll = filter.tagsAll?.filter { it.key != "d" && it.value.isNotEmpty() } ?: emptyMap()

        val reverseLookup = nonDTagsIn.isNotEmpty() || nonDTagsAll.isNotEmpty()

        // `#d` lives in event_headers.d_tag, whether it came under tags or
        // tagsAll (STORE-F05). Reading only tags["d"] here dropped a tagsAll d
        // from the tag-join/union/count/delete paths, so a delete whose only
        // field was tagsAll d deleted every row.
        val dTags = filter.dTagValues()
        val kinds = kindsWithAddress(filter.kinds, dTags)

        val needHeaders =
            with(filter) {
                (ids != null) || (dTags != null)
            }

        val hasHeaders =
            with(filter) {
                (ids != null) ||
                    (authors != null && authors.isNotEmpty()) ||
                    (kinds != null) ||
                    (dTags != null) ||
                    (since != null) ||
                    (until != null) ||
                    (limit != null)
            }

        // One value of each `tags` entry, and every value of `tagsAll`.
        val anyOf = nonDTagsIn.map { (name, values) -> values.map { hasher.hash(name, it) } }
        val allOf = nonDTagsAll.flatMap { (name, values) -> values.map { hasher.hash(name, it) } }.distinct()
        val tagJoins =
            (anyOf + allOf.map { listOf(it) })
                .take(MAX_TAG_JOINS)
                .mapIndexed { i, hashes -> Pair(if (i == 0) "event_tags" else "event_tags$i", hashes) }

        val projection =
            buildString {
                // always do tags if there are any
                if (reverseLookup) {
                    append("SELECT DISTINCT(event_tags.event_header_row_id) as row_id")
                    // rank is functionally determined by the row_id (one FTS
                    // row per event), so it doesn't change what DISTINCT folds.
                    if (emitRank) append(", ${fts.tableName}.rank as rank")
                    if (mustJoinSearch) {
                        append(" FROM ${fts.tableName} CROSS JOIN event_tags ON event_tags.event_header_row_id = ${fts.tableName}.rowid")
                    } else {
                        append(" FROM event_tags")
                    }

                    // it's quite rare to have 2 tags in the filter, but possible
                    tagJoins.drop(1).forEach { (table) ->
                        append(" INNER JOIN event_tags as $table ON $table.event_header_row_id = event_tags.event_header_row_id AND $table.created_at = event_tags.created_at")
                    }

                    if (needHeaders) {
                        append(" INNER JOIN event_headers ON event_headers.row_id = event_tags.event_header_row_id")
                    }
                } else if (mustJoinSearch) {
                    append("SELECT ${fts.tableName}.rowid as row_id")
                    if (emitRank) append(", ${fts.tableName}.rank as rank")
                    append(" FROM ${fts.tableName}")

                    if (hasHeaders) {
                        append(searchThenHeaders)
                    }
                } else {
                    // no tags and no search.
                    append("SELECT event_headers.row_id as row_id FROM event_headers")
                    append(headerIndexPin(filter.ids, filter.authors, kinds, dTags, filter.since, filter.until, filter.limit))
                }
            }

        val clause =
            where {
                // the order should match indexes
                // ids reduce the filter the most
                filter.ids?.let {
                    equalsOrIn("event_headers.id", it)
                }

                tagJoins.forEach { (table, hashes) -> equalsOrIn("$table.tag_hash", hashes) }
                anyOf.drop(tagJoins.size).forEach { hashes ->
                    raw("EXISTS (SELECT 1 FROM event_tags AS more WHERE more.event_header_row_id = event_tags.event_header_row_id AND more.tag_hash IN (${hashes.joinToString(",")}))")
                }
                val restOfAll = allOf.drop((tagJoins.size - anyOf.size).coerceAtLeast(0))
                if (restOfAll.isNotEmpty()) {
                    // The table holds a tag once per event.
                    raw("(SELECT COUNT(*) FROM event_tags AS more WHERE more.event_header_row_id = event_tags.event_header_row_id AND more.tag_hash IN (${restOfAll.joinToString(",")})) = ${restOfAll.size}")
                }

                // range search is bad but most of the time these are up the top with few elements.
                if (reverseLookup) {
                    kinds?.let {
                        equalsOrIn("event_tags.kind", it)
                    } ?: singleTagKinds(filter, nonDTagsIn, nonDTagsAll, hasher)?.let {
                        raw(it.sql, it.args)
                    }
                    filter.authors?.let {
                        equalsOrIn("event_tags.pubkey_hash", it.map { hasher.hash(it) })
                    }

                    filter.since?.let {
                        greaterThanOrEquals("event_tags.created_at", it)
                    }
                    filter.until?.let {
                        lessThanOrEquals("event_tags.created_at", it)
                    }

                    // there are indexes for these, starting with tags.
                    dTags?.let {
                        equalsOrIn("event_headers.d_tag", it)
                    }
                } else {
                    kinds?.let {
                        equalsOrIn("event_headers.kind", it)
                    }
                    if (!mustJoinSearch && mustListKinds(filter.ids, filter.authors, kinds, dTags, filter.since, filter.until, filter.limit)) {
                        raw("event_headers.kind IN ($STORED_KINDS)")
                    }
                    filter.authors?.let {
                        equalsOrIn("event_headers.pubkey", it)
                    }

                    // there are indexes for these, starting with tags.
                    dTags?.let {
                        equalsOrIn("event_headers.d_tag", it)
                    }

                    filter.since?.let {
                        greaterThanOrEquals("event_headers.created_at", it)
                    }
                    filter.until?.let {
                        lessThanOrEquals("event_headers.created_at", it)
                    }

                    if (!mustJoinSearch) addressableKinds(filter.ids, kinds, dTags)

                    // no need to add the replaceable because query_by_kind_pubkey_created already covers it
                    val isAllAddressable = kinds?.all { it.isAddressable() } ?: false
                    if (isAllAddressable) {
                        // matches unique index kind >= 30000 AND kind < 40000
                        raw("(event_headers.kind >= 30000 AND event_headers.kind < 40000)")
                    }
                }

                filter.search?.let {
                    if (it.isNotBlank()) {
                        match(fts.tableName, FtsQuery.of(it))
                    }
                }
            }

        val sql =
            buildString {
                append(projection)
                if (clause.conditions.isNotEmpty()) {
                    append(" WHERE ${clause.conditions}")
                }
                if (filter.limit != null) {
                    if (emitRank) {
                        // NIP-50: the LIMIT keeps the most RELEVANT rows, not
                        // the newest, so the inner cut is by rank too.
                        append(" ORDER BY rank")
                    } else if (reverseLookup) {
                        append(" ORDER BY event_tags.created_at DESC")
                    } else {
                        append(" ORDER BY event_headers.created_at DESC")
                        if (indexStrategy.useAndIndexIdOnOrderBy) append(", event_headers.id ASC")
                    }
                    append(" LIMIT ")
                    // SQLite reads a negative LIMIT as "no limit": clamp so a
                    // `limit: -1` returns nothing instead of every row (STORE-F12).
                    append(filter.limit.coerceAtLeast(0))
                }
            }

        return QuerySpec(sql, clause.args)
    }

    private fun makeSimpleSearch(
        search: String,
        ids: List<HexKey>? = null,
        authors: List<HexKey>? = null,
        kinds: List<Kind>? = null,
        dTags: List<String>? = null,
        since: Long? = null,
        until: Long? = null,
        limit: Int? = null,
    ): QuerySpec {
        val clause =
            where {
                // the order should match indexes
                // ids reduce the filter the most
                ids?.let {
                    equalsOrIn("event_headers.id", it)
                }

                match(fts.tableName, FtsQuery.of(search))

                kinds?.let {
                    equalsOrIn("event_headers.kind", it)
                }
                authors?.let {
                    equalsOrIn("event_headers.pubkey", it)
                }

                // there are indexes for these, starting with tags.
                dTags?.let {
                    equalsOrIn("event_headers.d_tag", it)
                }

                since?.let {
                    greaterThanOrEquals("event_headers.created_at", it)
                }
                until?.let {
                    lessThanOrEquals("event_headers.created_at", it)
                }

                // if this is a dTag filter, it is likely that all kinds are addressables
                // and so force the use of the addressable index
                if (dTags != null && kinds != null) {
                    if (kinds.all { it.isAddressable() }) {
                        // matches unique index kind >= 30000 AND kind < 40000
                        raw("(event_headers.kind >= 30000 AND kind < 40000)")
                    }
                }
            }

        val sql =
            buildString {
                append("SELECT event_headers.id, event_headers.pubkey, event_headers.created_at, event_headers.kind, event_headers.tags, event_headers.content, event_headers.sig FROM ${fts.tableName}")
                append(searchThenHeaders)
                if (clause.conditions.isNotEmpty()) {
                    append("\nWHERE ${clause.conditions}")
                }
                // NIP-50: search results are ordered by relevance ("quality of
                // search result"), not created_at, and the limit is applied
                // after the score. FTS5 exposes bm25 as the `rank` column (more
                // negative = more relevant), so ORDER BY rank ascending is
                // best-match-first. created_at DESC is only a tie-break so
                // equally-relevant matches come newest-first deterministically.
                append("\nORDER BY ${fts.tableName}.rank, event_headers.created_at DESC")
                if (indexStrategy.useAndIndexIdOnOrderBy) {
                    append(", event_headers.id ASC")
                }
                if (limit != null) {
                    append("\nLIMIT ")
                    append(limit.coerceAtLeast(0))
                }
            }

        return QuerySpec(sql, clause.args)
    }

    private fun makeSimpleQuery(
        project: Boolean,
        ids: List<HexKey>? = null,
        authors: List<HexKey>? = null,
        kinds: List<Kind>? = null,
        dTags: List<String>? = null,
        since: Long? = null,
        until: Long? = null,
        limit: Int? = null,
    ): QuerySpec {
        val listKinds = mustListKinds(ids, authors, kinds, dTags, since, until, limit)

        val clause =
            where {
                // the order should match indexes
                // ids reduce the filter the most
                ids?.let {
                    equalsOrIn("id", it)
                }

                kinds?.let {
                    equalsOrIn("kind", it)
                }
                if (listKinds) {
                    raw("kind IN ($STORED_KINDS)")
                }
                authors?.let {
                    equalsOrIn("pubkey", it)
                }

                // there are indexes for these, starting with tags.
                dTags?.let {
                    equalsOrIn("d_tag", it)
                }

                since?.let {
                    greaterThanOrEquals("created_at", it)
                }
                until?.let {
                    lessThanOrEquals("created_at", it)
                }

                // if this is a dTag filter, it is likely that all kinds are addressables
                // and so force the use of the addressable index
                if (dTags != null && kinds != null) {
                    if (kinds.all { it.isAddressable() }) {
                        // matches unique index kind >= 30000 AND kind < 40000
                        raw("(kind >= 30000 AND kind < 40000)")
                    }
                }
                addressableKinds(ids, kinds, dTags)
            }

        val orderBy = "created_at DESC" + if (indexStrategy.useAndIndexIdOnOrderBy) ", id ASC" else ""
        val pin = headerIndexPin(ids, authors, kinds, dTags, since, until, limit)

        // Several authors or kinds are several index ranges, each newest first, that SQLite sorts
        // into one. Sorted as whole rows, every candidate was read off the table, content and all,
        // to keep `limit` of them. The row ids alone come off the index, so only the rows that made
        // the cut are read. SQLite leaves a range as soon as it falls behind the limit's oldest
        // row, so this costs the ranges plus the limit, not the authors' history.
        // See quartz/plans/archive/2026-12-26-sqlite-store-stress.md.
        val severalRanges = listKinds || (authors != null && authors.size > 1) || (kinds != null && kinds.size > 1)
        val pickRowsFirst = project && severalRanges && limit != null && ids == null && dTags == null

        val sql =
            buildString {
                if (pickRowsFirst) {
                    append("SELECT id, pubkey, created_at, kind, tags, content, sig FROM (")
                    append("SELECT row_id FROM event_headers")
                } else if (project) {
                    append("SELECT id, pubkey, created_at, kind, tags, content, sig FROM event_headers")
                } else {
                    append("SELECT row_id FROM event_headers")
                }
                append(pin)
                if (clause.conditions.isNotEmpty()) {
                    append("\nWHERE ")
                    append(clause.conditions)
                }
                if (project) {
                    append("\nORDER BY ").append(orderBy)
                }
                if (limit != null) {
                    append("\nLIMIT ")
                    // negative LIMIT is unbounded in SQLite (STORE-F12)
                    append(limit.coerceAtLeast(0))
                }
                if (pickRowsFirst) {
                    append(") AS filtered CROSS JOIN event_headers ON event_headers.row_id = filtered.row_id")
                    append("\nORDER BY ").append(orderBy)
                }
            }

        return QuerySpec(sql, clause.args)
    }

    /**
     * The index to read a filter over `event_headers` alone from, as ` INDEXED BY …`, or empty to
     * let SQLite choose. Pinned where its choice was wrong, or changed with `ANALYZE` statistics:
     *
     *  - several authors: to get `ORDER BY created_at` for free, it scans a whole kind (or, with
     *    [IndexingStrategy.indexEventsByCreatedAtAlone], every event) and tests each row's author,
     *    instead of one seek per author. ~100x slower for `profiles` at 1M events
     *    (quartz/plans/archive/2026-07-04-profiles-query-plan.md).
     *  - a time window over the listed kinds ([mustListKinds]): with statistics, back to the scan.
     *  - ids: with statistics and `kinds`, it read the whole kind for a hundred ids.
     *  - `#d`: it read every addressable event of the kind to look at its `d`.
     *  - one author and no limit is always costed right and stays unpinned.
     */
    private fun headerIndexPin(
        ids: List<HexKey>?,
        authors: List<HexKey>?,
        kinds: List<Kind>?,
        dTags: List<String>?,
        since: Long?,
        until: Long?,
        limit: Int?,
    ): String =
        when {
            ids != null -> if (ids.isEmpty()) "" else " INDEXED BY event_headers_id"

            // Its `kind` range is in the query then (addressableKinds)
            dTags != null -> if (onlyAddressable(dTags) && kinds?.isEmpty() != true) " INDEXED BY addressable_idx" else ""

            authors == null -> if (mustListKinds(ids, authors, kinds, dTags, since, until, limit)) " INDEXED BY query_by_kind_created" else ""

            authors.size < 2 && limit == null -> ""

            // `kinds` given, or listed by [mustListKinds]
            kinds != null || mustListKinds(ids, authors, kinds, dTags, since, until, limit) -> " INDEXED BY query_by_kind_pubkey_created"

            indexStrategy.indexEventsByPubkeyAlone -> " INDEXED BY query_by_pubkey_created"

            else -> ""
        }

    /**
     * True for a filter with no `kinds` that has no index without them, on a store that didn't
     * opt into one ([IndexingStrategy.indexEventsByCreatedAtAlone],
     * [IndexingStrategy.indexEventsByPubkeyAlone]). Every index then starts with the kind, and
     * SQLite scans the table. A store holds few kinds, so naming them ([STORED_KINDS]) turns the
     * scan into one short range per kind (and author). Without a limit or a `since` most rows are
     * wanted, and the scan is right.
     *
     * The bet is on few kinds: 500 authors over 5,000 stored kinds is slower than the scan. A store
     * that takes any kind from anyone should turn on those two indexes, as geode does.
     */
    private fun mustListKinds(
        ids: List<HexKey>?,
        authors: List<HexKey>?,
        kinds: List<Kind>?,
        dTags: List<String>?,
        since: Long?,
        until: Long?,
        limit: Int?,
    ): Boolean =
        when {
            kinds != null || ids != null || dTags != null -> false
            authors != null -> !indexStrategy.indexEventsByPubkeyAlone && authors.size <= MAX_AUTHORS_TO_LIST_KINDS
            indexStrategy.indexEventsByCreatedAtAlone -> false
            else -> limit != null || since != null
        }

    /**
     * [mustListKinds] for one tag value and no `kinds` (`#p=[me]`, any kind), where the tag index
     * starts `(tag_hash, kind)`: the kinds stored under that value. Without it SQLite read and
     * sorted everything that ever carried the tag to return the newest few. Null when the filter
     * isn't that shape.
     */
    private fun singleTagKinds(
        filter: Filter,
        nonDTagsIn: Map<String, List<String>>,
        nonDTagsAll: Map<String, List<String>>,
        hasher: TagNameValueHasher,
    ): QuerySpec? {
        // A search starts from its hits, which a list of kinds only slows down.
        if (indexStrategy.indexTagsByCreatedAtAlone || (fts.enabled && hasSearchTerm(filter.search))) return null
        if (filter.limit == null && filter.since == null && filter.until == null) return null
        if (filter.ids != null || filter.authors != null || nonDTagsAll.isNotEmpty()) return null
        val (name, values) = nonDTagsIn.entries.singleOrNull() ?: return null
        val hash = hasher.hash(name, values.singleOrNull() ?: return null).toString()
        return QuerySpec("event_tags.kind IN ($KINDS_OF_TAG)", listOf(hash, hash))
    }

    /**
     * The headers of what a search found, in this order: `CROSS JOIN` keeps SQLite from reading the
     * headers first and starting the search over for each, which took a time window over a common
     * word from 80 ms to minutes. Every search starts from its hits, tags or not.
     */
    private val searchThenHeaders = " CROSS JOIN event_headers ON event_headers.row_id = ${fts.tableName}.rowid"

    /**
     * The kinds that can have one of [dTags]: only addressable events carry a non-empty one
     * (STORE-F05), so the others are left out, and with them a walk through all their events.
     */
    private fun kindsWithAddress(
        kinds: List<Kind>?,
        dTags: List<String>?,
    ): List<Kind>? = if (kinds == null || !onlyAddressable(dTags)) kinds else kinds.filter { it.isAddressable() }

    private fun onlyAddressable(dTags: List<String>?) = dTags != null && dTags.none { it.isEmpty() }

    /** `#d` with no `kinds`: naming the addressable ones lets SQLite use `addressable_idx`, not read every event. */
    private fun WhereClauseBuilder.addressableKinds(
        ids: List<HexKey>?,
        kinds: List<Kind>?,
        dTags: List<String>?,
    ) {
        if (ids == null && kinds == null && onlyAddressable(dTags)) {
            raw("(event_headers.kind >= 30000 AND event_headers.kind < 40000)")
            raw("event_headers.kind IN ($STORED_KINDS)")
        }
    }

    private companion object {
        /** SQLite joins at most 64 tables. A condition on one more tag than this is looked up per event. */
        private const val MAX_TAG_JOINS = 16

        /** Past this many authors, a seek per author and stored kind can cost more than the scan it replaces. */
        private const val MAX_AUTHORS_TO_LIST_KINDS = 500

        /** Every stored kind, one index seek each (a `DISTINCT` walks the whole index). */
        private const val STORED_KINDS =
            "WITH RECURSIVE stored(k) AS (" +
                "SELECT MIN(kind) FROM event_headers UNION ALL " +
                "SELECT (SELECT MIN(kind) FROM event_headers WHERE kind > stored.k) FROM stored WHERE stored.k IS NOT NULL" +
                ") SELECT k FROM stored WHERE k IS NOT NULL"

        /** Every kind stored under one tag hash, bound twice, one index seek each. */
        private const val KINDS_OF_TAG =
            "WITH RECURSIVE tagged(k) AS (" +
                "SELECT MIN(kind) FROM event_tags WHERE tag_hash = ? UNION ALL " +
                "SELECT (SELECT MIN(kind) FROM event_tags WHERE tag_hash = ? AND kind > tagged.k) FROM tagged WHERE tagged.k IS NOT NULL" +
                ") SELECT k FROM tagged WHERE k IS NOT NULL"
    }

    class FilterWithDTags(
        val ids: List<HexKey>? = null,
        val authors: List<HexKey>? = null,
        val kinds: List<Kind>? = null,
        val dTags: List<String>? = null,
        val nonDTagsIn: Map<String, List<String>>? = null,
        val nonDTagsAll: Map<String, List<String>>? = null,
        val since: Long? = null,
        val until: Long? = null,
        val limit: Int? = null,
        val search: String? = null,
    ) {
        fun isSimpleSearch() =
            search != null &&
                search.isNotBlank() &&
                (nonDTagsIn == null || nonDTagsIn.isEmpty()) &&
                (nonDTagsAll == null || nonDTagsAll.isEmpty())

        // can be resolved with just event_headers
        fun isSimpleQuery() =
            (nonDTagsIn == null || nonDTagsIn.isEmpty()) &&
                (nonDTagsAll == null || nonDTagsAll.isEmpty()) &&
                // blank = no search constraint (STORE-S01); FTS5 rejects a blank MATCH
                (search == null || search.isBlank())
    }

    fun Filter.toFilterWithDTags(): FilterWithDTags =
        FilterWithDTags(
            ids = ids,
            authors = authors,
            kinds = kindsWithAddress(kinds, dTagValues()),
            dTags = dTagValues(),
            nonDTagsIn = tags?.filter { it.key != "d" }?.ifEmpty { null },
            nonDTagsAll = tagsAll?.filter { it.key != "d" && it.value.isNotEmpty() }?.ifEmpty { null },
            since = since,
            until = until,
            limit = limit,
            search = search,
        )

    /**
     * The `#d` values a filter matches against `event_headers.d_tag` (STORE-F05): `tags["d"]`,
     * else `tagsAll["d"]` (an event has one d-tag, so AND-across-values degrades to IN). Every
     * path reads it from here so none of them can drop it.
     */
    fun Filter.dTagValues(): List<String>? = tags?.get("d") ?: tagsAll?.get("d")?.ifEmpty { null }

    data class QuerySpec(
        val sql: String,
        val args: List<String> = emptyList(),
    )
}
