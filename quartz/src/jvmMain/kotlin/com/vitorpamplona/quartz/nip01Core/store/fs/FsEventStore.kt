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

import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.core.supersedes
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.FtsReindexProgress
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RejectionReason
import com.vitorpamplona.quartz.nip01Core.store.sqlite.DefaultIndexingStrategy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.IndexingStrategy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.TagNameValueHasher
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip50Search.deletesNothing
import com.vitorpamplona.quartz.nip50Search.strippingSearchExtensions
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.nio.channels.NonWritableChannelException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists

/**
 * Filesystem-backed `IEventStore`. Each event is stored as a JSON file at
 * `events/<aa>/<bb>/<id>.json` (atomic tmp+rename) with `mtime` set to
 * `event.createdAt`. Hardlink indexes under `idx/` make filtered queries
 * cheap — see [FsIndexer] and [FsQueryPlanner].
 *
 * Step 2 scope: kind / author / owner / tag indexes; query planner with
 * post-filter via `FilterMatcher`; `count`. Later steps: replaceable /
 * addressable slots, NIP-09 tombstones, NIP-40 expiration, NIP-50 FTS,
 * NIP-62 vanish, transactions, scrub.
 */
open class FsEventStore(
    val root: Path,
    indexingStrategy: IndexingStrategy = DefaultIndexingStrategy(),
    /**
     * Optional relay URL the store is acting on behalf of. Used by
     * NIP-62 [RequestToVanishEvent.shouldVanishFrom] scoping. When
     * `null`, only "ALL_RELAYS" vanish requests cascade — matches
     * `SQLiteEventStore`'s relay arg semantics.
     */
    override val relay: NormalizedRelayUrl? = null,
    /**
     * How to render an event to JSON before writing the canonical file.
     * Default is the compact NIP-01 form ([Event.toJson]); CLIs that
     * surface store files to humans pass a pretty-printer instead. The
     * stored bytes are not re-used for signature checks anyway —
     * verification re-canonicalises — so format is purely a UX choice.
     */
    private val eventToJson: (Event) -> String = Event::toJson,
) : IEventStore {
    private val layout = FsLayout(root)
    private val hasher: TagNameValueHasher
    private val indexer: FsIndexer
    private val slots: FsSlots
    private val tombstones: FsTombstones
    private val planner: FsQueryPlanner
    private val lockManager: FsLockManager

    init {
        Files.createDirectories(root)
        lockManager = FsLockManager(root)
        if (!layout.idx.exists() || !layout.idxFts.exists() || !root.resolve(FsLayout.SEED_FILE).exists()) {
            lockManager.withWriteLock {
                finishSwap()
                layout.ensureSkeleton()
                val _ = layout.readOrCreateSeed()
            }
        } else {
            layout.ensureSkeleton()
        }
        hasher = TagNameValueHasher(layout.readOrCreateSeed())
        indexer = FsIndexer(layout, hasher, indexingStrategy)
        slots = FsSlots(layout, indexer)
        tombstones = FsTombstones(layout)
        planner = FsQueryPlanner(layout, hasher, slots)
        // Neither may keep the store from opening: it can still be read on a full disk, or a read-only one.
        try {
            finishWrites()
            slotKindsWithoutAClass()
        } catch (e: IOException) {
            Log.w("FsEventStore", "Could not finish what an earlier run left in $root", e)
        } catch (e: NonWritableChannelException) {
            Log.w("FsEventStore", "Could not finish what an earlier run left in $root", e)
        }
    }

    /**
     * Finishes the writes a killed process, a full disk or an I/O error cut short: [insertLocked]
     * keeps the event in `.staging/` until everything it does is done. One whose event was never
     * committed is undone. Under the lock, so what another process is writing now is not touched.
     */
    private fun finishWrites() {
        if (FsLayout.listing(layout.staging).isEmpty()) return
        lockManager.withWriteLock {
            // Events before the ones they evict (`.evicted`): those only go if the new one is in.
            val (evicted, written) = FsLayout.listing(layout.staging).partition { it.fileName.toString().endsWith(FsSlots.EVICTED) }
            for (file in written) {
                val event = slots.readSlot(file)
                if (event != null && FsLayout.isId(event.id)) {
                    if (readEvent(event.id) != null) finish(event) else indexer.unlink(event)
                }
                file.deleteIfExists()
            }
            for (file in evicted) {
                val event = slots.readSlot(file)
                val winner = event?.let { slots.slotPathFor(it) }?.let { slots.winner(it) }
                if (event != null && winner != null && winner.id != event.id) slots.remove(event)
                file.deleteIfExists()
            }
        }
    }

    /**
     * Once per store: addressable events of a kind Quartz has no class for were stored without a
     * slot, so no version replaced another and no address deletion found them (STORE-W02). Gives
     * each address its newest version and removes the rest, as SQLite's v8 migration does.
     */
    private fun slotKindsWithoutAClass() {
        val done = root.resolve(".slots-by-kind")
        if (done.exists()) return
        lockManager.withWriteLock {
            for (dir in FsLayout.listing(layout.idxKind)) {
                val kind = dir.fileName.toString().toIntOrNull() ?: continue
                if (!kind.isAddressable() || EventFactory.probe(kind) is AddressableEvent) continue
                for (entry in FsLayout.listing(dir)) {
                    val event = FsLayout.parseEntry(entry.fileName.toString())?.let { readEvent(it.second) } ?: continue
                    if (tombstoneRejection(event) == null) settle(event) else deleteLocked(event.id)
                }
            }
            Files.writeString(done, "")
        }
    }

    // ------------------------------------------------------------------
    // Insert
    // ------------------------------------------------------------------

    /**
     * Writes [event]. A refused event (expired, deleted, vanished,
     * outranked by a stored replaceable, or already stored) is dropped
     * without an error; [batchInsert] says which of these happened.
     */
    override suspend fun insert(event: Event) {
        lockManager.withWriteLock {
            insertLocked(event)
        }
    }

    /**
     * Writes each event in order under one write lock and reports what
     * happened to it with the same outcomes as `SQLiteEventStore`: a relay
     * turns them into OK frames and fans out only the accepted ones.
     */
    override suspend fun batchInsert(events: List<Event>): List<IEventStore.InsertOutcome> =
        lockManager.withWriteLock {
            events.map { event ->
                try {
                    insertLocked(event)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    IEventStore.InsertOutcome.Failed((if (e is FileSystemException) e.reason else e.message) ?: e::class.simpleName ?: RejectionReason.INSERT_FAILED)
                }
            }
        }

    private fun insertLocked(event: Event): IEventStore.InsertOutcome {
        // Ephemeral events are accepted but never stored (NIP-01), as in SQLite.
        if (event.kind.isEphemeral()) return IEventStore.InsertOutcome.Accepted
        if (isAlreadyExpired(event)) return IEventStore.InsertOutcome.Rejected(RejectionReason.EXPIRED)
        tombstoneRejection(event)?.let { return IEventStore.InsertOutcome.Rejected(it) }

        val slot = slots.slotPathFor(event)
        val existingSlot = slot?.let { slots.winner(it) }
        if (existingSlot != null &&
            (
                existingSlot.createdAt > event.createdAt ||
                    (existingSlot.createdAt == event.createdAt && existingSlot.id <= event.id)
            )
        ) {
            // Existing slot winner outranks the incoming event under NIP-01
            // (later createdAt, or same createdAt with the lexically smaller
            // id). Matches the ReplaceableModule / AddressableModule trigger
            // condition in SQLite.
            return if (existingSlot.id == event.id) {
                IEventStore.InsertOutcome.Rejected(RejectionReason.DUPLICATE)
            } else {
                IEventStore.InsertOutcome.Rejected(RejectionReason.REPLACED)
            }
        }

        val canonical = layout.canonical(event.id)
        if (canonical.exists()) {
            if (readEvent(event.id) != null) {
                // Already written, perhaps by an insert that failed after that.
                finish(event)
                return IEventStore.InsertOutcome.Rejected(RejectionReason.DUPLICATE)
            }
            // Damaged: no query finds it, so it is not stored.
            canonical.deleteIfExists()
        }

        // Its own file comes last: until then no query finds the event, and a retry starts over. The
        // staged one stays until the rest is done too, for [finishWrites].
        val tmp = Files.createTempFile(layout.staging, event.id, FsLayout.JSON_EXT)
        try {
            Files.writeString(tmp, eventToJson(event))
            Files.setLastModifiedTime(tmp, FileTime.from(event.createdAt, TimeUnit.SECONDS))
            indexer.link(event, tmp)
            Files.createDirectories(canonical.parent)
            commit(tmp, canonical)
        } catch (t: Throwable) {
            val _ = runCatching { tmp.deleteIfExists() }
            val _ = runCatching { indexer.unlink(event) }
            throw t
        }
        finish(event)
        tmp.deleteIfExists()
        return IEventStore.InsertOutcome.Accepted
    }

    private fun commit(
        tmp: Path,
        canonical: Path,
    ) {
        try {
            Files.createLink(canonical, tmp)
        } catch (_: FileSystemException) {
            // No room for one more link, or no links here: the event is still written whole, or not at all.
            Files.move(tmp, canonical, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: UnsupportedOperationException) {
            Files.move(tmp, canonical, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    /** What a stored [event] does to others. Can be done again. */
    private fun finish(event: Event) {
        settle(event)
        if (event is DeletionRequestEvent) processDeletion(event, layout.canonical(event.id))
        if (event is RequestToVanishEvent) processVanish(event, layout.canonical(event.id))
    }

    /** Leaves one version at the address of a stored [event]: it, or the one that outranks it. */
    private fun settle(event: Event) {
        val slot = slots.slotPathFor(event) ?: return
        val winner = slots.winner(slot)
        when {
            winner?.id == event.id -> {}

            winner == null || event.supersedes(winner) -> {
                slots.install(slot, layout.canonical(event.id), event, winner)
            }

            else -> {
                deleteLocked(event.id)
            }
        }
    }

    /**
     * Source of "now" in unix seconds. Defaults to [TimeUtils.now]; tests
     * override this via a subclass so NIP-40 expiration behaviour (insert
     * guard and periodic sweep) can be driven deterministically without
     * waiting on the wall clock or patching a global time source.
     */
    protected open fun now(): Long = TimeUtils.now()

    /**
     * NIP-40 pre-insert guard. Parity with SQLite's `reject_expired_events`
     * trigger: an event whose expiration tag is `<= now` is rejected
     * outright. The `<= 0` clause matches the SQLite check that ignores
     * non-positive expiration values.
     */
    private fun isAlreadyExpired(event: Event): Boolean {
        val exp = event.expiration() ?: return false
        if (exp <= 0) return false
        return exp <= now()
    }

    /**
     * NIP-09 pre-insert guard. Parity with SQLite's `reject_deleted_events`
     * BEFORE INSERT trigger: id and addr tombstones only block when the
     * deletion's author matches the candidate event's owner pubkey —
     * SQLite checks `event_tags.pubkey_hash = NEW.pubkey_owner_hash`. For
     * GiftWraps the owner is the recipient (p-tag), matching `pubkey_
     * owner_hash`. Addr tombstones additionally enforce the
     * `event.createdAt <= cutoff` window.
     */
    private fun tombstoneRejection(event: Event): String? {
        val ownerPubKey = indexer.ownerPubKey(event)
        // A kind 5 against a kind 5 or a kind 62 has no effect (NIP-09, NIP-62), so an id
        // tombstone never blocks one; the vanish horizon below still does (NIP-62 deletes them).
        if (!event.isImmuneToDeletionRequests()) {
            if (tombstones.isDeletedBy(event.id, ownerPubKey)) return RejectionReason.DELETED
        }
        if (event.kind.isAddressable()) {
            val cutoff = tombstones.addrTombstoneCutoff(event.kind, event.pubKey, event.tags.dTag())
            if (cutoff != null && event.createdAt <= cutoff) return RejectionReason.DELETED
        }
        if (event.kind.isReplaceable()) {
            val cutoff = tombstones.addrTombstoneCutoff(event.kind, event.pubKey, "")
            if (cutoff != null && event.createdAt <= cutoff) return RejectionReason.DELETED
        }
        // NIP-62: any event whose owner has an active vanish request with
        // createdAt >= event.createdAt is rejected. Owner is the recipient
        // for GiftWrap, matching SQLite's `pubkey_owner_hash`.
        val vanishCutoff = tombstones.vanishCutoff(indexer.ownerHash(event))
        if (vanishCutoff != null && event.createdAt <= vanishCutoff) return RejectionReason.VANISHED
        return null
    }

    /**
     * Applies a kind-5 deletion's side effects: cascade-deletes each
     * target owned by the deletion author (matching SQLite's `pubkey_
     * owner_hash` check, which covers GiftWrap recipients), clears any
     * slot the targets owned, and installs tombstone hardlinks so
     * future re-inserts are blocked.
     */
    private fun processDeletion(
        deletion: DeletionRequestEvent,
        deletionCanonical: java.nio.file.Path,
    ) {
        val ownerHashOfDeletion = hasher.hash(deletion.pubKey)

        for (targetId in deletion.deleteEventIds()) {
            // Whatever 64 characters the sender wrote: only an id names an event, and a file.
            if (!FsLayout.isId(targetId)) continue
            val targetEvent = readEvent(targetId)
            // Deleting a deletion or a vanish request has no effect: no cascade, no tombstone.
            // A target not stored yet still gets its tombstone; [tombstoneRejection] ignores it
            // for those kinds when the target arrives.
            if (targetEvent != null && targetEvent.isImmuneToDeletionRequests()) continue
            if (targetEvent != null && indexer.ownerHash(targetEvent) == ownerHashOfDeletion) deleteLocked(targetId)
            tombstones.installId(targetId, deletion.pubKey, deletionCanonical)
        }

        for (addr in deletion.deleteAddresses()) {
            // Per NIP-09 only the original author can delete their own
            // addressable. If the deletion's author doesn't own the
            // address, ignore both the cascade AND the tombstone install
            // — otherwise a stranger's stray `a`-tag would block the
            // legitimate owner from re-publishing.
            if (addr.pubKeyHex != deletion.pubKey) continue

            val slot =
                when {
                    addr.kind.isReplaceable() && addr.dTag.isEmpty() -> layout.replaceableSlot(addr.kind, addr.pubKeyHex)
                    addr.kind.isAddressable() -> layout.addressableSlot(addr.kind, addr.pubKeyHex, addr.dTag)
                    else -> null
                }
            if (slot != null) {
                val winner = slots.readSlot(slot)
                if (winner != null && winner.createdAt <= deletion.createdAt) {
                    slots.remove(winner)
                    slots.clear(slot)
                }
            }
            tombstones.installAddr(addr.kind, addr.pubKeyHex, addr.dTag, deletion, deletionCanonical)
        }
    }

    override suspend fun transaction(body: IEventStore.ITransaction.() -> Unit) =
        lockManager.withWriteLock {
            var ended = false
            val txn =
                object : IEventStore.ITransaction {
                    override fun insert(event: Event) {
                        check(!ended) { "The transaction has ended" }
                        insertLocked(event)
                    }
                }
            try {
                txn.body()
            } finally {
                ended = true
            }
        }

    // ------------------------------------------------------------------
    // Query
    // ------------------------------------------------------------------

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Event> query(filter: Filter): List<T> {
        val out = mutableListOf<T>()
        query<T>(filter) { out.add(it) }
        return out
    }

    /**
     * A deduplicated union with per-filter limits, presented as ONE newest-first list (STORE-F07),
     * as the SQLite store's `UNION … ORDER BY created_at DESC` is: each filter's own page comes
     * back newest first, so concatenating them put a later filter's newer events after an earlier
     * filter's older ones. When every filter searches, each branch keeps its relevance order
     * instead (STORE-S02 orders such a REQ by relevance, not time).
     */
    override suspend fun <T : Event> query(filters: List<Filter>): List<T> {
        if (filters.size == 1) return query(filters[0])
        val seen = HashSet<HexKey>()
        val out = mutableListOf<T>()
        filters.forEach { f ->
            query<T>(f) { if (seen.add(it.id)) out.add(it) }
        }
        if (!filters.all { !it.search.isNullOrBlank() }) out.sortByDescending { it.createdAt }
        return out
    }

    override suspend fun <T : Event> query(
        filter: Filter,
        onEach: (T) -> Unit,
    ) {
        // Every read path (list/streaming query, count, delete-by-filter,
        // negentropy snapshot) funnels through here, so this is the one
        // place this store strips NIP-50 extension tokens: the FTS token
        // index would otherwise require `include` / `spam` as literal AND
        // terms. NIP-50 says unsupported extensions are ignored, so an
        // extensions-only search collapses to an unconstrained query.
        val stripped = filter.strippingSearchExtensions()
        val limit = stripped.limit ?: Int.MAX_VALUE
        if (limit <= 0) return
        var emitted = 0
        val seenIds = HashSet<HexKey>()
        val seenSlots = HashSet<Path>()
        for (candidate in planner.plan(stripped)) {
            if (emitted >= limit) break
            if (!seenIds.add(candidate.id)) continue
            val event = candidate.event ?: readEvent(candidate.id) ?: continue
            if (!stripped.match(event)) continue
            // Newest first: a second version is one being replaced right now.
            if (slots.slotPathFor(event)?.let(seenSlots::add) == false) continue
            @Suppress("UNCHECKED_CAST")
            onEach(event as T)
            emitted++
        }
    }

    /** The streaming form of [query]: a multi-filter union is collected and ordered first. */
    override suspend fun <T : Event> query(
        filters: List<Filter>,
        onEach: (T) -> Unit,
    ) {
        if (filters.size == 1) return query(filters[0], onEach)
        query<T>(filters).forEach(onEach)
    }

    override suspend fun count(filter: Filter): Int {
        var n = 0
        query<Event>(filter) { n++ }
        return n
    }

    override suspend fun count(filters: List<Filter>): Int {
        var n = 0
        query<Event>(filters) { n++ }
        return n
    }

    // ------------------------------------------------------------------
    // Delete
    // ------------------------------------------------------------------

    /**
     * Safe-by-default: an empty filter (or a list of only empty filters)
     * deletes nothing, so a stray `delete(Filter())` cannot wipe the
     * entire store. This is asymmetric with `query(Filter())` which
     * intentionally returns every event — same contract as `SQLiteEventStore`.
     */
    override suspend fun delete(filter: Filter) =
        lockManager.withWriteLock {
            // The emptiness check runs on the STRIPPED filter: an
            // extensions-only search (`search = "language:en"`) strips to
            // an empty filter, which must delete nothing — not everything.
            if (filter.deletesNothing()) return@withWriteLock
            val ids = ArrayList<HexKey>()
            query<Event>(filter) { ids.add(it.id) }
            ids.forEach { deleteLocked(it) }
        }

    /** See [delete] for the empty-filter contract. */
    override suspend fun delete(filters: List<Filter>) =
        lockManager.withWriteLock {
            val nonEmpty = filters.filterNot { it.deletesNothing() }
            if (nonEmpty.isEmpty()) return@withWriteLock
            val ids = HashSet<HexKey>()
            query<Event>(nonEmpty) { ids.add(it.id) }
            ids.forEach { deleteLocked(it) }
        }

    /** Delete an event by id. Returns 1 if a file was removed, 0 otherwise. */
    suspend fun delete(id: HexKey): Int =
        lockManager.withWriteLock {
            deleteLocked(id)
        }

    private fun deleteLocked(id: HexKey): Int {
        if (!FsLayout.isId(id)) return 0
        // Without its tags the index links can't be found: they stay, skipped, until [compact].
        val event = readEvent(id) ?: return if (layout.canonical(id).deleteIfExists()) 1 else 0
        val removed = slots.remove(event)
        val slot = slots.slotPathFor(event)
        if (slot != null && slots.readSlot(slot)?.id == id) slots.clear(slot)
        return if (removed) 1 else 0
    }

    /**
     * NIP-62 right-to-vanish processing. When the kind-62 event scopes
     * to this store's relay (or "ALL_RELAYS"), install/replace the
     * vanish tombstone keyed by owner hash and cascade-delete every
     * event from that owner with `createdAt < vanish.createdAt`. Mirrors
     * SQLite's `delete_events_on_event_vanish` AFTER-INSERT trigger.
     */
    private fun processVanish(
        event: RequestToVanishEvent,
        canonical: java.nio.file.Path,
    ) {
        if (!event.shouldVanishFrom(relay)) return
        val ownerHash = hasher.hash(event.pubKey)
        if (!tombstones.installVanish(ownerHash, event, canonical)) return

        // Cascade: walk idx/owner/<ownerHex>/, delete every event whose
        // ts < vanish.createdAt. The vanish event's own ts equals
        // vanish.createdAt so it survives.
        val ownerDir = layout.idxOwner.resolve(FsLayout.hashHex(ownerHash))
        val toDelete = ArrayList<HexKey>()
        for (entry in FsLayout.listing(ownerDir)) {
            val parsed = FsLayout.parseEntry(entry.fileName.toString()) ?: continue
            if (parsed.first < event.createdAt) toDelete.add(parsed.second)
        }
        // Already inside the writer lock (insertLocked → processVanish);
        // call the locked variant to avoid trying to re-suspend on the
        // public `delete(id)` from a non-suspend body.
        toDelete.forEach { deleteLocked(it) }
    }

    /**
     * Sweep expired events. Walks `idx/expires_at/`, parses `<exp>-<id>`
     * filenames, and deletes any entry whose `exp < now`. Matches SQLite's
     * `expiration < unixepoch()` predicate (note: strict `<`, not `<=`).
     */
    override suspend fun deleteExpiredEvents() =
        lockManager.withWriteLock {
            val now = now()
            for (entry in FsLayout.listing(layout.idxExpiresAt)) {
                val (expiration, id) = FsLayout.parseEntry(entry.fileName.toString()) ?: continue
                if (expiration >= now) continue
                deleteLocked(id)
                entry.deleteIfExists()
            }
        }

    override fun close() {
        lockManager.close()
    }

    // ------------------------------------------------------------------
    // Maintenance
    // ------------------------------------------------------------------

    /**
     * Rebuild every `idx/` entry from the canonical events. Safe to run
     * after external edits, or on a store an older version left half
     * written: it also leaves one version per address, and applies stored
     * vanish requests again. Tombstones and the seed file are left
     * untouched — tombstone removal is treated as a deliberate "un-forget"
     * by the user.
     *
     * Built beside the old index and swapped in, so queries keep their
     * answers meanwhile.
     */
    fun scrub() =
        lockManager.withWriteLock {
            finishWrites()
            deleteRecursively(root.resolve(NEW_IDX))
            val fresh = FsLayout(root, NEW_IDX).also { it.ensureSkeleton() }
            val freshIndexer = indexer.over(fresh)
            val versions = ArrayList<HexKey>()
            Files.walk(layout.events).use { stream ->
                for (path in stream) {
                    if (!path.fileName.toString().endsWith(FsLayout.JSON_EXT)) continue
                    val event = slots.readSlot(path) ?: continue
                    freshIndexer.link(event, path)
                    if (slots.slotPathFor(event) != null) versions.add(event.id)
                }
            }
            swap(layout.idx, fresh.idx)
            for (id in versions) readEvent(id)?.let(::settle)
            for (tombstone in FsLayout.listing(layout.tombstonesVanish)) {
                val event = slots.readSlot(tombstone)
                if (event is RequestToVanishEvent) processVanish(event, tombstone)
            }
        }

    /** Puts [fresh] where [current] is, which is gone for an instant: [finishSwap] if killed in it. */
    private fun swap(
        current: Path,
        fresh: Path,
    ) {
        val old = root.resolve(OLD_IDX)
        deleteRecursively(old)
        if (current.exists()) Files.move(current, old, StandardCopyOption.ATOMIC_MOVE)
        Files.move(fresh, current, StandardCopyOption.ATOMIC_MOVE)
        deleteRecursively(old)
        deleteRecursively(root.resolve(NEW_IDX))
    }

    private fun finishSwap() {
        val fresh = root.resolve(NEW_IDX)
        val freshFts = fresh.resolve(FsLayout.IDX_FTS)
        if (!root.resolve(OLD_IDX).exists()) return
        if (!layout.idx.exists() && fresh.exists()) {
            Files.move(fresh, layout.idx, StandardCopyOption.ATOMIC_MOVE)
        } else if (layout.idx.exists() && !layout.idxFts.exists() && freshFts.exists()) {
            Files.move(freshFts, layout.idxFts, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    /**
     * Drop dangling `idx/` entries whose canonical no longer exists.
     * Cheaper than [scrub] because it never opens an event JSON; it just
     * stats the canonical path encoded in the index entry filename.
     * Then removes the directories left empty: nothing else does.
     */
    fun compact() =
        lockManager.withWriteLock {
            if (!Files.isDirectory(layout.idx)) return@withWriteLock
            Files.walk(layout.idx).use { stream ->
                for (path in stream) {
                    if (!Files.isRegularFile(path)) continue
                    val parsed = FsLayout.parseEntry(path.fileName.toString()) ?: continue
                    if (!layout.canonical(parsed.second).exists()) {
                        Files.deleteIfExists(path)
                    }
                }
            }
            val trees = setOf(layout.idxKind, layout.idxAuthor, layout.idxOwner, layout.idxTag, layout.idxExpiresAt, layout.idxFts)
            val dirs = Files.walk(layout.idx).use { stream -> stream.filter { Files.isDirectory(it) }.toList() }
            for (dir in dirs.asReversed()) {
                if (dir != layout.idx && dir !in trees && FsLayout.listing(dir).isEmpty()) dir.deleteIfExists()
            }
        }

    /**
     * Wipe and rebuild only the `idx/fts/` tree from the stored events.
     * See [IEventStore.reindexFullTextSearch] for when to call this.
     *
     * Unlike [scrub] (which rebuilds every index tree from a full
     * `events/` walk), this touches nothing but FTS and reads only the
     * events whose kind is searchable today: it drives the walk from
     * `idx/kind/<k>/`, which already lists exactly the live canonical
     * events per kind, and skips kind directories that don't map to a
     * [SearchableEvent]. The bulk of non-searchable events (reactions,
     * zaps, follow lists, …) is never opened.
     */
    override suspend fun reindexFullTextSearch() =
        lockManager.withWriteLock {
            deleteRecursively(root.resolve(NEW_IDX))
            val fresh = FsLayout(root, NEW_IDX)
            Files.createDirectories(fresh.idxFts)
            val freshIndexer = indexer.over(fresh)

            for (kindDir in FsLayout.listing(layout.idxKind)) {
                val kind = kindDir.fileName.toString().toIntOrNull() ?: continue
                if (!isSearchableKind(kind)) continue
                for (entry in FsLayout.listing(kindDir)) {
                    val id = FsLayout.parseEntry(entry.fileName.toString())?.second ?: continue
                    val event = readEvent(id) ?: continue
                    freshIndexer.linkFts(event, layout.canonical(id))
                }
            }
            swap(layout.idxFts, fresh.idxFts)
        }

    /**
     * Resumable, additive FTS rebuild. See
     * [IEventStore.reindexFullTextSearch] for the loop contract.
     *
     * The cursor is the next searchable kind to process, so the store is
     * walked one `idx/kind/<k>/` directory at a time — that keeps the
     * scan linear (each directory is listed once, never re-sorted) at the
     * cost of pausing only between kinds: a single huge kind is processed
     * in one batch. [batchSize] is a soft floor — whole kinds are
     * processed until at least that many events have been (re)linked,
     * then the call yields. Linking is idempotent ([FsIndexer.linkFts]
     * ignores an existing hardlink), so nothing is wiped and search stays
     * usable throughout; replaying a kind after a crash is harmless.
     */
    override suspend fun reindexFullTextSearch(
        resumeFrom: String?,
        batchSize: Int,
    ): FtsReindexProgress =
        lockManager.withWriteLock {
            if (!Files.isDirectory(layout.idxKind)) {
                return@withWriteLock FtsReindexProgress(cursor = null, processedThisBatch = 0, done = true)
            }
            Files.createDirectories(layout.idxFts)

            val resumeKind = resumeFrom?.toIntOrNull()
            val target = batchSize.coerceAtLeast(1)
            val pending =
                Files
                    .list(layout.idxKind)
                    .use { dirs -> dirs.map { it.fileName.toString() }.toList() }
                    .mapNotNull { it.toIntOrNull() }
                    .filter { isSearchableKind(it) && (resumeKind == null || it >= resumeKind) }
                    .sorted()

            var processed = 0
            var index = 0
            while (index < pending.size) {
                val kind = pending[index]
                Files.list(layout.kindDir(kind)).use { entries ->
                    for (entry in entries) {
                        val id = FsLayout.parseEntry(entry.fileName.toString())?.second ?: continue
                        val event = readEvent(id) ?: continue
                        indexer.linkFts(event, layout.canonical(id))
                        processed++
                    }
                }
                index++
                if (processed >= target) break
            }

            val done = index >= pending.size
            FtsReindexProgress(
                cursor = if (done) null else pending[index].toString(),
                processedThisBatch = processed,
                done = done,
            )
        }

    /**
     * True when [kind] currently parses to a [SearchableEvent], decided by
     * one [EventFactory.probe] per kind (a kind whose class is picked by
     * tags answers as its primary class; [FsIndexer.linkFts] still checks
     * each event itself).
     */
    private fun isSearchableKind(kind: Int): Boolean = EventFactory.probe(kind) is SearchableEvent

    private fun deleteRecursively(p: java.nio.file.Path) {
        if (!Files.exists(p)) return
        Files.walk(p).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    /** Null for one that is not there, and for a damaged one: it failed every query that came across it. */
    private fun readEvent(id: HexKey): Event? = if (FsLayout.isId(id)) slots.readSlot(layout.canonical(id)) else null

    private companion object {
        const val NEW_IDX = "idx.new"
        const val OLD_IDX = "idx.old"
    }
}

/** Kind 5 deletion requests and kind 62 vanish requests: a kind 5 against them has no effect. */
private fun Event.isImmuneToDeletionRequests() = kind == DeletionRequestEvent.KIND || kind == RequestToVanishEvent.KIND
