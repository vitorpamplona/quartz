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
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.BaseReplaceableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.addressOrNull
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.store.owner
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag

class EventIndexesModule(
    val hasher: (db: SQLiteConnection) -> TagNameValueHasher,
    val indexStrategy: IndexingStrategy = DefaultIndexingStrategy(),
) : IModule {
    override fun create(db: SQLiteConnection) {
        db.execSQL(
            """
            CREATE TABLE event_headers (
                row_id INTEGER PRIMARY KEY AUTOINCREMENT,
                id TEXT NOT NULL,
                pubkey TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                kind INTEGER NOT NULL,
                d_tag TEXT,
                tags TEXT NOT NULL,
                content TEXT NOT NULL,
                sig TEXT NOT NULL,
                pubkey_owner_hash INTEGER NOT NULL,
                etag_hash INTEGER,
                atag_hash INTEGER
            )
            """.trimIndent(),
        )

        createTagsTable(db, "event_tags")

        // queries by ID (load events)
        db.execSQL("CREATE UNIQUE INDEX event_headers_id       ON event_headers (id)")

        val orderBy =
            if (indexStrategy.useAndIndexIdOnOrderBy) {
                "created_at DESC, id ASC"
            } else {
                "created_at DESC"
            }

        // queries by limit (latest records), since, until (sync all) alone without any filter by kind.. rare
        if (indexStrategy.indexEventsByCreatedAtAlone) {
            db.execSQL("CREATE INDEX query_by_created_at_id        ON event_headers ($orderBy)")
        }

        // queries by author only, no kind — "everything by these pubkeys"
        // (profile archives, migration/backup tools). Relays need it;
        // clients query their supported kinds and can skip it.
        if (indexStrategy.indexEventsByPubkeyAlone) {
            db.execSQL("CREATE INDEX query_by_pubkey_created       ON event_headers (pubkey, $orderBy)")
        }

        // queries by kind only, mostly used in Global Feeds when author is not important.
        db.execSQL("CREATE INDEX query_by_kind_created         ON event_headers (kind, $orderBy)")

        // queries by kind + pubkey, but not d-tag, even if they are replaceables and addressables, by date.
        db.execSQL("CREATE INDEX query_by_kind_pubkey_created  ON event_headers (kind, pubkey, $orderBy)")

        createTagIndexes(db)

        createHeadersUpdateGuard(db)
        createTagsUpdateGuard(db)
    }

    /** Prevent updates to maintain immutability */
    private fun createHeadersUpdateGuard(db: SQLiteConnection) =
        db.execSQL(
            """
            CREATE TRIGGER event_headers_prevent_update
            BEFORE UPDATE ON event_headers
            FOR EACH ROW
            BEGIN
                SELECT RAISE(ABORT, 'Error: Updates are not allowed.');
            END;
            """.trimIndent(),
        )

    /**
     * One row per event and distinct indexable tag, clustered by event. `WITHOUT ROWID` makes the
     * primary key the table itself, so:
     *
     *  - deleting an event finds its tags by the key's prefix, with no index just for that;
     *  - an event's rows, inserted in hash order, append to the end of the table;
     *  - every index on this table ends with the key, so it holds the event's row id, and a tag
     *    lookup or a count never reads the table.
     */
    private fun createTagsTable(
        db: SQLiteConnection,
        name: String,
    ) = db.execSQL(
        """
        CREATE TABLE $name (
            event_header_row_id INTEGER NOT NULL,
            tag_hash INTEGER NOT NULL,
            created_at INTEGER NOT NULL,
            kind INTEGER NOT NULL,
            pubkey_hash INTEGER NOT NULL,
            PRIMARY KEY (event_header_row_id, tag_hash),
            FOREIGN KEY (event_header_row_id) REFERENCES event_headers(row_id) ON DELETE CASCADE
        ) WITHOUT ROWID
        """.trimIndent(),
    )

    private fun createTagIndexes(db: SQLiteConnection) {
        // ---------------------------------------------------------------------------
        // These next 3 are a very slow indexes (80% of the insert time goes here)
        // ---------------------------------------------------------------------------
        if (indexStrategy.indexTagsByCreatedAtAlone) {
            // First one is only needed if the user is searching by tags without a kind.
            db.execSQL("CREATE INDEX query_by_tags_hash          ON event_tags (tag_hash, created_at DESC)")
        }

        // This is the default index for most clients: tags by specific kinds that are supported by the client.
        db.execSQL("CREATE INDEX query_by_tags_hash_kind         ON event_tags (tag_hash, kind, created_at DESC)")

        // this one is to allow search of tags by kind and author at the same time: NIP-04 DMs, reports,
        if (indexStrategy.indexTagsWithKindAndPubkey) {
            db.execSQL("CREATE INDEX query_by_tags_hash_kind_pubkey  ON event_tags (tag_hash, kind, pubkey_hash, created_at DESC)")
        }
    }

    private fun createTagsUpdateGuard(db: SQLiteConnection) =
        db.execSQL(
            """
            CREATE TRIGGER event_tags_prevent_update
            BEFORE UPDATE ON event_tags
            FOR EACH ROW
            BEGIN
                SELECT RAISE(ABORT, 'Error: Updates are not allowed.');
            END;
            """.trimIndent(),
        )

    /**
     * v7 → v8 migration: rebuilds `event_tags` clustered by event ([createTagsTable]), folding a
     * tag an event repeats, and leaving out tags whose event is gone (a tool that deleted with foreign
     * keys off): copying one fails, and the store would never open again. No trigger may name `event_tags` meanwhile (SQLite checks them all on a
     * rename): the caller drops and recreates `reject_deleted_events` around it. 13 to 23 s per
     * million events, in the migration transaction.
     */
    internal fun migrateV7ClusterTags(db: SQLiteConnection) {
        createTagsTable(db, "event_tags_v8")
        db.execSQL(
            """
            INSERT OR IGNORE INTO event_tags_v8 (event_header_row_id, tag_hash, created_at, kind, pubkey_hash)
            SELECT event_header_row_id, tag_hash, created_at, kind, pubkey_hash FROM event_tags
            WHERE event_header_row_id IN (SELECT row_id FROM event_headers)
            ORDER BY event_header_row_id, tag_hash
            """.trimIndent(),
        )
        // Dropping the table drops the indexes the current strategy doesn't name, and what ANALYZE
        // learned about it, which the planner would then be missing beside event_headers' own.
        val indexes = db.texts("SELECT sql FROM sqlite_master WHERE type = 'index' AND tbl_name = 'event_tags' AND sql IS NOT NULL AND name <> 'fk_event_tags_header_id'")
        val analyzed = db.exists("SELECT 1 FROM sqlite_master WHERE name = 'sqlite_stat1'", emptyArray()) && db.exists("SELECT 1 FROM sqlite_stat1 WHERE tbl = 'event_tags'", emptyArray())
        db.execSQL("DROP TABLE event_tags")
        db.execSQL("ALTER TABLE event_tags_v8 RENAME TO event_tags")
        createTagIndexes(db)
        val created = db.texts("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'event_tags'")
        indexes.filter { sql -> created.none { sql.contains(Regex("\\b$it\\b")) } }.forEach { db.execSQL(it) }
        if (analyzed) {
            db.execSQL("PRAGMA analysis_limit = 400")
            db.execSQL("ANALYZE event_tags")
            db.execSQL("PRAGMA analysis_limit = 0")
        }
        createTagsUpdateGuard(db)
    }

    /**
     * v7 → v8 migration, second part: gives replaceable and addressable events of a kind Quartz had
     * no class for the `d_tag` and `atag_hash` that [insert] now stores by kind. Without them every
     * version was kept, `#d` missed them and a deletion by address neither removed nor blocked them.
     * Only the version that wins at each address (NIP-01) stays, unless a stored kind 5 deletes it.
     */
    internal fun migrateV7AddressUnknownKinds(db: SQLiteConnection) {
        class Row(
            val rowId: Long,
            val id: String,
            val pubkey: String,
            val createdAt: Long,
            val kind: Int,
            val dTag: String,
        )
        val rows = ArrayList<Row>()
        db
            .prepare(
                """
                SELECT row_id, id, pubkey, created_at, kind, tags FROM event_headers
                WHERE ((kind >= 10000 AND kind < 20000) OR (kind >= 30000 AND kind < 40000)) AND atag_hash IS NULL
                """.trimIndent(),
            ).use { stmt ->
                while (stmt.step()) {
                    val kind = stmt.getInt(4)
                    val dTag = if (kind.isAddressable()) OptimizedJsonMapper.fromJsonToTagArray(stmt.getText(5)).dTag() else BaseReplaceableEvent.FIXED_D_TAG
                    rows.add(Row(stmt.getLong(0), stmt.getText(1), stmt.getText(2), stmt.getLong(3), kind, dTag))
                }
            }
        if (rows.isEmpty()) return

        val hasher = hasher(db)
        // The range lets SQLite use addressable_idx: without it each row walked every event its
        // author has of the kind. Of a replaceable kind there is one, by its unique index.
        val addressable = "kind = ? AND pubkey = ? AND d_tag = ? AND kind >= 30000 AND kind < 40000"
        val replaceable = "kind = ? AND pubkey = ? AND d_tag = ?"
        db.execSQL("DROP TRIGGER event_headers_prevent_update")
        for (row in rows) {
            val here = if (row.kind.isAddressable()) addressable else replaceable
            val address = arrayOf<Any>(row.kind, row.pubkey, row.dTag)
            val atagHash = hasher.hashATag(AddressSerializer.assemble(row.kind, row.pubkey, row.dTag))
            db.execSQL("DELETE FROM event_headers WHERE $here AND (created_at < ? OR (created_at = ? AND id > ?))", arrayOf<Any>(*address, row.createdAt, row.createdAt, row.id))
            val gone =
                db.exists("SELECT 1 FROM event_headers WHERE $here", address) ||
                    db.exists(
                        "SELECT 1 FROM event_tags WHERE tag_hash = ? AND kind = 5 AND created_at >= ? AND pubkey_hash = ?",
                        arrayOf<Any>(atagHash, row.createdAt, hasher.hash(row.pubkey)),
                    )
            if (gone) {
                db.execSQL("DELETE FROM event_headers WHERE row_id = ?", arrayOf(row.rowId))
            } else {
                db.execSQL("UPDATE event_headers SET d_tag = ?, atag_hash = ? WHERE row_id = ?", arrayOf<Any>(row.dTag, atagHash, row.rowId))
            }
        }
        createHeadersUpdateGuard(db)
    }

    private fun SQLiteConnection.texts(sql: String): List<String> =
        prepare(sql).use { stmt ->
            val out = ArrayList<String>()
            while (stmt.step()) out.add(stmt.getText(0))
            out
        }

    private fun SQLiteConnection.exists(
        sql: String,
        args: Array<Any>,
    ): Boolean =
        prepare(sql).use { stmt ->
            args.forEachIndexed { i, arg -> stmt.bindAny(i + 1, arg) }
            stmt.step()
        }

    override fun drop(db: SQLiteConnection) {
        db.execSQL("DROP TABLE IF EXISTS event_tags")
        db.execSQL("DROP TABLE IF EXISTS event_headers")
    }

    /**
     * v2 → v3 migration: the authors-only index arrived after v2 schemas
     * shipped. Backfills it (idempotently) for strategies that want it;
     * everyone else just gets the version bump.
     */
    fun migrateV2AddPubkeyIndex(db: SQLiteConnection) {
        if (!indexStrategy.indexEventsByPubkeyAlone) return
        db.execSQL("CREATE INDEX IF NOT EXISTS query_by_pubkey_created ON event_headers (pubkey, ${orderByColumns()})")
    }

    private fun orderByColumns() =
        if (indexStrategy.useAndIndexIdOnOrderBy) {
            "created_at DESC, id ASC"
        } else {
            "created_at DESC"
        }

    /**
     * Materializes any flag-gated index the current [indexStrategy] wants
     * but the on-disk schema predates. Flags are runtime configuration, not
     * schema — a deployment can flip one without a `user_version` bump — so
     * this runs idempotently on every open. The first open after enabling a
     * flag pays a one-time index build over the existing rows; subsequent
     * opens are no-ops. A disabled flag never drops an existing index (that
     * stays an operator decision).
     */
    fun ensureOptionalIndexes(db: SQLiteConnection) {
        if (indexStrategy.indexEventsByCreatedAtAlone) {
            db.execSQL("CREATE INDEX IF NOT EXISTS query_by_created_at_id ON event_headers (${orderByColumns()})")
        }
        if (indexStrategy.indexEventsByPubkeyAlone) {
            db.execSQL("CREATE INDEX IF NOT EXISTS query_by_pubkey_created ON event_headers (pubkey, ${orderByColumns()})")
        }
        if (indexStrategy.indexTagsByCreatedAtAlone) {
            db.execSQL("CREATE INDEX IF NOT EXISTS query_by_tags_hash ON event_tags (tag_hash, created_at DESC)")
        }
        if (indexStrategy.indexTagsWithKindAndPubkey) {
            db.execSQL("CREATE INDEX IF NOT EXISTS query_by_tags_hash_kind_pubkey ON event_tags (tag_hash, kind, pubkey_hash, created_at DESC)")
        }
    }

    val sqlInsertHeader =
        """
        INSERT INTO event_headers
            (id, pubkey, created_at, kind, tags, content, sig, d_tag, pubkey_owner_hash, etag_hash, atag_hash)
        VALUES
            (?, ?, ?, ?, ?, CAST(? AS TEXT), ?, ?, ?, ?, ?)
        """.trimIndent()

    val sqlInsertTags =
        """
        INSERT INTO event_tags
            (event_header_row_id, tag_hash, created_at, kind, pubkey_hash)
        VALUES
            (?,?,?,?,?)
        """.trimIndent()

    fun insert(
        event: Event,
        db: SQLiteConnection,
    ): Long {
        val hasher = hasher(db)

        val kindLong = event.kind.toLong()
        val pubkeyHash = hasher.hash(event.pubKey)

        val ownerKey = event.owner()
        val eventOwnerHash = if (ownerKey == event.pubKey) pubkeyHash else hasher.hash(ownerKey)

        val eTagHash = hasher.hashETag(event.id)

        db.prepare(sqlInsertHeader).use { stmt ->
            stmt.bindText(1, event.id)
            stmt.bindText(2, event.pubKey)
            stmt.bindLong(3, event.createdAt)
            stmt.bindLong(4, kindLong)
            stmt.bindText(5, OptimizedJsonMapper.toJson(event.tags))
            // Bound as text, SQLite takes a leading byte order mark off, and the content no longer matches the id.
            if (event.content.startsWith('\uFEFF') || event.content.startsWith('\uFFFE')) {
                stmt.bindBlob(6, event.content.encodeToByteArray())
            } else {
                stmt.bindText(6, event.content)
            }
            stmt.bindText(7, event.sig)
            // By kind, not by class: a replaceable Quartz has no class for is one all the same.
            val dTag = event.addressOrNull()?.dTag ?: (event as? AddressableEvent)?.dTag()
            if (dTag != null) {
                stmt.bindText(8, dTag)
                stmt.bindLong(9, eventOwnerHash)
                stmt.bindLong(10, eTagHash)
                stmt.bindLong(11, hasher.hashATag(AddressSerializer.assemble(event.kind, event.pubKey, dTag)))
            } else {
                stmt.bindNull(8)
                stmt.bindLong(9, eventOwnerHash)
                stmt.bindLong(10, eTagHash)
                stmt.bindNull(11)
            }
            stmt.step()
        }

        val headerId = db.lastInsertRowId()

        db.prepare(sqlInsertTags).use { stmtTags ->
            // sorting helps SQLLite by avoiding
            // rebalancing the tree every new insert
            // A LongArray, not an ArrayList<Long>: no boxed hash per tag.
            val tags = event.tags
            val indexableTags = LongArray(tags.size)
            var count = 0
            for (idx in tags.indices) {
                val tag = tags[idx]
                if (indexStrategy.shouldIndex(event.kind, tag)) {
                    indexableTags[count++] = hasher.hashTag(tag[0], tag[1])
                }
            }
            indexableTags.sort(0, count)
            for (i in 0 until count) {
                // An event may repeat a tag; the table holds it once.
                if (i > 0 && indexableTags[i] == indexableTags[i - 1]) continue
                stmtTags.bindLong(1, headerId)
                stmtTags.bindLong(2, indexableTags[i])
                stmtTags.bindLong(3, event.createdAt)
                stmtTags.bindLong(4, kindLong)
                stmtTags.bindLong(5, pubkeyHash)
                stmtTags.step()
                stmtTags.reset()
            }
        }

        return headerId
    }

    override fun deleteAll(db: SQLiteConnection) {
        db.execSQL("DELETE FROM event_tags")
        db.execSQL("DELETE FROM event_headers")
    }
}
