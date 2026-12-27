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
package com.vitorpamplona.quartz.nip01Core.store

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip40Expiration.isExpired
import com.vitorpamplona.quartz.nip50Search.deletesNothing
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reactive façade over any [IEventStore]. Publishes a [StoreChange]
 * on [changes] for every accepted mutation so projections can stay in
 * sync without re-querying.
 *
 * - Non-ephemeral [insert] / [transaction] entries forward to the
 *   inner store. On rejection (expired, NIP-09 / NIP-62 tombstone,
 *   NIP-01 supersession loser) the throw propagates and nothing is
 *   emitted.
 * - Ephemeral events (kinds `20000-29999`) skip the inner store but
 *   still emit. Already-expired ephemerals are silently dropped.
 * - [delete] and [deleteExpiredEvents] also emit so projections drop
 *   the matching slots in memory.
 * - Every other member (queries, counts, negentropy snapshots, FTS
 *   maintenance) goes to [inner] by delegation, so a store's own
 *   implementation is never replaced by an [IEventStore] default. None of
 *   them change an event, so none emits.
 */
class ObservableEventStore(
    val inner: IEventStore,
) : IEventStore by inner {
    /**
     * Held from a write to its announcement, so changes are announced in the order they were made:
     * a delete that overtook the insert before it left the event in every projection for good.
     */
    private val writes = Mutex()

    /**
     * Never suspends the announcement: the write is made by then, and a cancelled one would go
     * unannounced, or a collector that writes back wait for itself. A collector that falls behind
     * costs memory.
     */
    private val _changes =
        MutableSharedFlow<StoreChange>(
            replay = 0,
            extraBufferCapacity = Int.MAX_VALUE,
        )

    /** Stream of mutations accepted by this layer. See [StoreChange] for the cases. */
    val changes: SharedFlow<StoreChange> = _changes.asSharedFlow()

    /**
     * One [Insert] per accepted event; one [DeleteByFilter] per
     * `delete(filter[s])`; one [DeleteExpired] per
     * `deleteExpiredEvents()` sweep. The cutoff carried by
     * [DeleteExpired] is pinned at the moment the sweep ran so
     * projections drop exactly the events the store dropped.
     */
    sealed interface StoreChange {
        data class Insert(
            val event: Event,
        ) : StoreChange

        data class DeleteByFilter(
            val filters: List<Filter>,
        ) : StoreChange

        data class DeleteExpired(
            val asOf: Long? = null,
        ) : StoreChange
    }

    private fun announce(change: StoreChange) {
        val _ = _changes.tryEmit(change)
    }

    override suspend fun insert(event: Event) {
        if (event.kind.isEphemeral()) {
            // Ephemeral kinds bypass persistence. We still drop ones
            // that are already expired — they were never going to live
            // long enough for a UI to render them.
            if (event.isExpired()) return
            announce(StoreChange.Insert(event))
            return
        }
        // Non-ephemeral: let the inner store enforce expiration,
        // tombstones, supersession, etc. If it refuses, we never emit.
        writes.withLock {
            // A store may also drop an event without throwing (FsEventStore): only an outcome says so.
            val outcome = inner.batchInsert(listOf(event)).single()
            // Again for the exception it throws, unless it was a passing failure.
            if (outcome !is IEventStore.InsertOutcome.Accepted) inner.insert(event)
            if (outcome !is IEventStore.InsertOutcome.Rejected) announce(StoreChange.Insert(event))
        }
    }

    override suspend fun batchInsert(events: List<Event>): List<IEventStore.InsertOutcome> {
        // Split into ephemeral (no-store) and persistable, delegate the
        // persistable subset to the inner store's batched path so we
        // keep the group-commit win, then merge outcomes back in input
        // order. Already-expired ephemerals are dropped (matching
        // [insert]). Accepted events are emitted on [_changes] only
        // after the inner batch returns, so a commit failure that
        // converts everything to Failed suppresses the emits.
        if (events.isEmpty()) return emptyList()

        val outcomes = arrayOfNulls<IEventStore.InsertOutcome>(events.size)
        val persistableIndices = ArrayList<Int>(events.size)
        val persistable = ArrayList<Event>(events.size)
        for (i in events.indices) {
            val event = events[i]
            if (event.kind.isEphemeral()) {
                outcomes[i] =
                    if (event.isExpired()) {
                        IEventStore.InsertOutcome.Rejected(RejectionReason.EXPIRED)
                    } else {
                        IEventStore.InsertOutcome.Accepted
                    }
            } else {
                persistableIndices.add(i)
                persistable.add(event)
            }
        }

        writes.withLock {
            if (persistable.isNotEmpty()) {
                val innerOutcomes = inner.batchInsert(persistable)
                for (j in persistable.indices) {
                    outcomes[persistableIndices[j]] = innerOutcomes[j]
                }
            }

            for (i in events.indices) {
                if (outcomes[i] is IEventStore.InsertOutcome.Accepted) {
                    announce(StoreChange.Insert(events[i]))
                }
            }
        }

        // Every index in `events.indices` was populated above (either
        // from the ephemeral pre-pass or the `inner.batchInsert`
        // result), so no nulls remain. `requireNoNulls()` enforces
        // that with a runtime check instead of an unchecked cast.
        return outcomes.requireNoNulls().asList()
    }

    override suspend fun transaction(body: IEventStore.ITransaction.() -> Unit) {
        val accepted = ArrayList<Event>()
        writes.withLock {
            inner.transaction {
                val innerTxn = this
                val wrapped =
                    object : IEventStore.ITransaction {
                        override fun insert(event: Event) {
                            if (event.kind.isEphemeral()) {
                                // Same ephemeral handling as the single-event
                                // path. The inner txn never sees these so the
                                // store's batch contains only persistable
                                // events.
                                if (event.isExpired()) return
                                accepted.add(event)
                                return
                            }
                            innerTxn.insert(event)
                            accepted.add(event)
                        }
                    }
                wrapped.body()
            }
            // Emit only after the inner transaction commits. If it throws
            // / rolls back, `accepted` is discarded.
            for (e in accepted) announce(StoreChange.Insert(e))
        }
    }

    override suspend fun delete(filter: Filter) = delete(listOf(filter)) { inner.delete(filter) }

    override suspend fun delete(filters: List<Filter>) = delete(filters) { inner.delete(filters) }

    private suspend inline fun delete(
        filters: List<Filter>,
        delete: () -> Unit,
    ) = writes.withLock {
        // Only the store can tell which events a `search` or a `limit` picks: those are announced by id.
        val (byStore, byMatch) = filters.filterNot { it.deletesNothing() }.partition { it.limit != null || !it.search.isNullOrBlank() }
        val picked = if (byStore.isEmpty()) emptyList() else inner.snapshotIdsForNegentropy(byStore).map { it.id }
        delete()
        val gone = if (picked.isEmpty()) byMatch else byMatch + Filter(ids = picked)
        if (gone.isNotEmpty()) announce(StoreChange.DeleteByFilter(gone))
    }

    override suspend fun deleteExpiredEvents() {
        // Pin the cutoff before forwarding so the projection's drop
        // matches the store's drop exactly. The store's SQL uses
        // `unixepoch()` so there's still a small skew, but pinning at
        // call time is closer than letting each projection use its
        // own clock when the event is processed.
        val asOf = TimeUtils.now()
        writes.withLock {
            inner.deleteExpiredEvents()
            announce(StoreChange.DeleteExpired(asOf))
        }
    }
}
