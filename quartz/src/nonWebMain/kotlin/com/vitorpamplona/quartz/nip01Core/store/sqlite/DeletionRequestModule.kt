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
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseReplaceableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent

class DeletionRequestModule(
    val hasher: (db: SQLiteConnection) -> TagNameValueHasher,
    val indexStrategy: IndexingStrategy = DefaultIndexingStrategy(),
) : IModule {
    fun rejectDeletedEventsSQLTemplate(): String =
        if (indexStrategy.indexTagsWithKindAndPubkey) {
            """
            |SELECT 1 FROM event_tags
            |WHERE
            |    event_tags.tag_hash IN (NEW.etag_hash, NEW.atag_hash) AND
            |    event_tags.kind = 5 AND
            |    event_tags.pubkey_hash = NEW.pubkey_owner_hash AND
            |    event_tags.created_at >= NEW.created_at
            """.trimMargin()
        } else {
            """
            |SELECT 1 FROM event_tags
            |WHERE
            |    event_tags.tag_hash IN (NEW.etag_hash, NEW.atag_hash) AND
            |    event_tags.kind = 5 AND
            |    event_tags.created_at >= NEW.created_at AND
            |    event_tags.pubkey_hash = NEW.pubkey_owner_hash
            """.trimMargin()
        }

    /**
     * Creates a trigger to reject events that have been
     * deleted by ID or ATag including GiftWraps that
     * must be checked against the p-tag (pubkey_owner_hash).
     *
     * Deletion requests (kind 5) and vanish requests (kind 62) are exempt:
     * NIP-09 and NIP-62 both say a kind 5 against them "has no effect", so a
     * kind 5 naming one neither deletes it ([deleteSQL]) nor blocks it from
     * arriving later (STORE-D05).
     */
    override fun create(db: SQLiteConnection) {
        val sql = rejectDeletedEventsSQLTemplate().replace("\n", "\n                    ")
        db.execSQL(
            """
            CREATE TRIGGER reject_deleted_events
            BEFORE INSERT ON event_headers
            FOR EACH ROW
            WHEN NEW.kind NOT IN ($IMMUNE_KINDS)
            BEGIN
                SELECT RAISE(ABORT, 'blocked: a deletion event exists')
                WHERE EXISTS (
                    $sql
                );
            END;
            """.trimIndent(),
        )
    }

    override fun drop(db: SQLiteConnection) {}

    /**
     * v5 → v6 migration: replaces a pre-v6 `reject_deleted_events` trigger,
     * which also blocked kind 5 and kind 62 events named by a stored kind 5,
     * with the one [create] builds. Runs inside the migration transaction.
     */
    fun migrateV5ExemptDeletionAndVanishRequests(db: SQLiteConnection) {
        db.execSQL("DROP TRIGGER IF EXISTS reject_deleted_events")
        create(db)
    }

    /** Runs [rebuild] with `reject_deleted_events` gone, for a migration that replaces `event_tags`, which it reads. */
    internal fun withoutRejectTrigger(
        db: SQLiteConnection,
        rebuild: () -> Unit,
    ) {
        db.execSQL("DROP TRIGGER IF EXISTS reject_deleted_events")
        rebuild()
        create(db)
    }

    override fun deleteAll(db: SQLiteConnection) {}

    fun insert(
        event: Event,
        db: SQLiteConnection,
    ): Int {
        if (event !is DeletionRequestEvent) return 0

        var deletedRows = 0
        deleteSQL(event, hasher(db)).forEach { delete ->
            db.execSQL(delete.sql, delete.args)
            deletedRows += db.changes()
        }
        return deletedRows
    }

    /**
     * The rows [event], a kind 5, will delete once inserted, `(created_at, id)`: the delete
     * statements of [deleteSQL] run as selects, before them. Empty when [event] is no kind 5;
     * null when it names more than [limit] rows (the caller rebuilds what it tracks instead of
     * itemizing).
     */
    fun rowsDeletedBy(
        event: Event,
        db: SQLiteConnection,
        limit: Int,
    ): Set<IdAndTime>? {
        if (event !is DeletionRequestEvent) return emptySet()
        val rows = LinkedHashSet<IdAndTime>()
        deleteSQL(event, hasher(db)).forEach { delete ->
            db.prepare(selectSQL(delete, limit + 1)).use { stmt ->
                delete.args.forEachIndexed { i, arg -> stmt.bindAny(i + 1, arg) }
                while (stmt.step()) rows.add(IdAndTime(stmt.getLong(0), stmt.getText(1)))
            }
            if (rows.size > limit) return null
        }
        return rows
    }

    /** [delete] as the `SELECT created_at, id` [rowsDeletedBy] runs before it, same predicate. */
    internal fun selectSQL(
        delete: SqlArgs,
        limit: Int,
    ): String = "SELECT created_at, id FROM event_headers" + delete.sql.substringAfter("DELETE FROM event_headers") + " LIMIT $limit"

    /**
     * [deleteSQL] in as many statements as it takes: SQLite refuses one with over 32,766 values or
     * 1,000 `OR`s, and the kind 5 with it.
     */
    private fun deleteSQL(
        event: DeletionRequestEvent,
        hasher: TagNameValueHasher,
    ): List<SqlArgs> =
        event.deleteEventIds().chunked(MAX_IDS).flatMap { deleteSQL(event.pubKey, event.createdAt, it, emptyList(), hasher) } +
            event.deleteAddresses().chunked(MAX_ADDRESSES).flatMap { deleteSQL(event.pubKey, event.createdAt, emptyList(), it, hasher) }

    /**
     * Creates a Delete statement that correctly deletes by id,
     * by address and by replaceable (no d-tag) using each index
     * appropriately, including GiftWraps where the owner is the
     * p-tag (via event_header.pubkey_owner_hash).
     *
     * Per NIP-09, address-based deletes (a-tag) MUST only remove
     * events with `created_at <= deletion.created_at`.
     */
    fun deleteSQL(
        pubkey: HexKey,
        createdAt: Long,
        idValues: List<String>,
        addresses: List<Address>,
        hasher: TagNameValueHasher,
    ): List<SqlArgs> {
        val owner = hasher.hash(pubkey)
        val idParams = idValues.joinToString(",") { "?" }

        // aligns each type of param with the need to filter d-tag
        // and thus each index type
        val addressablesByKind = addresses.filter { it.kind.isAddressable() && it.pubKeyHex == pubkey }.groupBy { it.kind }
        // `10002:<pubkey>:x` is no replaceable's address, so the reject trigger never blocks by it either.
        val replaceablesByKind = addresses.filter { it.kind.isReplaceable() && it.pubKeyHex == pubkey && it.dTag == BaseReplaceableEvent.FIXED_D_TAG }.groupBy { it.kind }

        val addressableParams =
            addressablesByKind.keys.joinToString("\n                    OR\n                        ") {
                val tagList = addressablesByKind[it]
                if (tagList == null) {
                    ""
                } else if (tagList.size == 1) {
                    "(kind = ? AND pubkey = ? AND d_tag = ?)"
                } else {
                    "(kind = ? AND pubkey = ? AND d_tag IN (${tagList.joinToString(",") { "?" }}))"
                }
            }

        val addressableValues =
            addressablesByKind.flatMap {
                listOf<Any>(it.key.toLong(), pubkey) + it.value.map { it.dTag }
            }

        val replaceableKindsParam = replaceablesByKind.keys.joinToString(",") { "?" }
        val replaceableKindsValues = replaceablesByKind.keys.map { it.toLong() }

        // `+pubkey_owner_hash`: without ANALYZE stats, three or more ids made SQLite pick
        // query_by_owner_created over the unique id index, walking every event of the author,
        // gift wraps included, under the writer. The unary + keeps the owner a filter on the
        // rows the id index finds. [rowsDeletedBy] runs the same predicate as a select.
        val deleteById =
            if (idValues.isNotEmpty()) {
                SqlArgs(
                    """
                    DELETE FROM event_headers
                    WHERE
                        id IN ($idParams) AND
                        +pubkey_owner_hash = ? AND
                        kind NOT IN ($IMMUNE_KINDS)
                    """.trimIndent(),
                    idValues.plus(owner).toTypedArray(),
                )
            } else {
                null
            }

        val deleteByAddress =
            if (addressableValues.isNotEmpty()) {
                SqlArgs(
                    """
                    DELETE FROM event_headers
                    WHERE (
                        $addressableParams
                    ) AND
                        kind >= 30000 AND kind < 40000 AND
                        +created_at <= ?
                    """.trimIndent(),
                    (addressableValues + createdAt).toTypedArray(),
                )
            } else {
                null
            }

        val deleteByReplaceable =
            if (replaceableKindsParam.isNotEmpty()) {
                SqlArgs(
                    """
                    DELETE FROM event_headers
                    WHERE
                        kind IN ($replaceableKindsParam) AND
                        pubkey = ? AND
                        ((kind in (0,3)) OR (kind >= 10000 AND kind < 20000)) AND
                        created_at <= ?
                    """.trimIndent(),
                    (replaceableKindsValues.plus(pubkey) + createdAt).toTypedArray(),
                )
            } else {
                null
            }

        return listOfNotNull(deleteById, deleteByAddress, deleteByReplaceable)
    }

    companion object {
        private const val MAX_IDS = 10_000
        private const val MAX_ADDRESSES = 500

        /**
         * The kinds a kind 5 cannot delete or block: deletion requests (NIP-09, "Deletion
         * Request of a Deletion Request") and vanish requests (NIP-62). Only the id path
         * needs it; neither kind is replaceable or addressable, so no `a` tag reaches them.
         */
        private const val IMMUNE_KINDS = "${DeletionRequestEvent.KIND}, ${RequestToVanishEvent.KIND}"
    }

    class SqlArgs(
        val sql: String,
        val args: Array<Any>,
    )
}
