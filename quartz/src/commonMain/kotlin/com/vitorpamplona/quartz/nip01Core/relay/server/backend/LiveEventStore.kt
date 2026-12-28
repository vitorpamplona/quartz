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
package com.vitorpamplona.quartz.nip01Core.relay.server.backend

import com.vitorpamplona.negentropy.storage.IStorage
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.filters.FilterIndex
import com.vitorpamplona.quartz.nip01Core.relay.server.FanoutExecutor
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip01Core.store.RawEvent
import com.vitorpamplona.quartz.nip01Core.store.StoreQueryContext
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A reactive event store that combines historical data retrieval with live event streaming.
 *
 * This class wraps an [IEventStore] to provide real-time updates. When a [query] is executed,
 * it first replays all matching historical events from the underlying store, signals the
 * End of Stored Events (EOSE), and then continues to stream matching new events as they
 * are inserted.
 *
 * Live fanout from [submit] / [insert] to interested subscribers is index-driven via
 * [FilterIndex]: each REQ ([openSubscription], or [query] / [queryRaw]) registers its
 * filters; on accepted ingest the index returns
 * the (much smaller) candidate set and we deliver only to those whose filters actually
 * match. This avoids the quadratic O(N_subscribers × N_filters_per_sub) per-event walk
 * that a SharedFlow-based broadcast would do. The index is partitioned by the
 * connection's [FanoutExecutor], so each delivery thread matches its own subscriptions
 * (see [fanout]).
 *
 * As a [LiveSubscriptionBackend], a REQ is a registration plus its replay
 * ([openSubscription]); nothing stays suspended once the replay reaches EOSE.
 * [query] and [queryRaw] wrap the same registration for callers of the plain
 * [SessionBackend] contract.
 *
 * NIP-50 `search` strings are handed to the store **verbatim**, extension
 * tokens included: whether `include:spam` is a directive, ignorable noise,
 * or poison for a text engine is a property of the store, so each
 * [IEventStore] implementation makes that call itself (see the NIP-50
 * contract on [IEventStore] — the built-in SQLite and filesystem stores
 * strip the tokens at their own boundary). This layer also installs a
 * [StoreQueryContext] around each store call so observer-relative stores
 * can read the connection's NIP-42 identity.
 *
 * A REQ's live events never precede its EOSE. Its index entry is registered before the
 * replay starts, so an event accepted mid-replay is not missed, but the event is HELD and
 * forwarded right after EOSE: everything before EOSE is the stored answer the filters'
 * `limit` bounds, as NIP-01 defines it, and a ranked NIP-50 page is not interleaved with
 * whatever the relay happened to accept while ranking it.
 *
 * @property store The underlying persistent storage for events.
 * @property ingest The writer pipeline, quartz's group-commit [IngestQueue] unless the
 *  store brings its own. Accepted events fan out via the index; rejected events do not.
 * @property maxHeldBeforeEose How many live events one REQ may hold while its replay runs.
 *  Past it the held events are forwarded at once and later ones as they arrive, ahead of
 *  EOSE: a slow replay under heavy ingest then costs the REQ its clean `limit`, never an
 *  event and never unbounded memory. 1,000 with the two-argument constructor; 0 holds
 *  nothing, every live event forwarding as it arrives, as before the hold existed. Pass
 *  [DEFAULT_MAX_HELD_BEFORE_EOSE] to keep that default with the longer constructors.
 * @param writeIsFilterLocal Whether an accepted event changes what [store] answers only the way
 *  the store rules say a write does: it joins the sets of the filters it matches, and it removes
 *  what it supersedes (a replaceable or addressable version) or deletes (a kind 5, a kind 62),
 *  for every caller alike. Then a NEG-OPEN snapshot of filters the write cannot touch stays
 *  cached across it. A store whose answers also follow something a write feeds (an observer's
 *  trust built from follow lists or provider lists, a spam score built from reports) answers
 *  false for those events, and each of them drops every cached snapshot. `null`: true for every
 *  event on Quartz's SQLite `EventStore`, false for every event on any other store, a wrapper of
 *  it included, since it may gate (STORE-O01). Called once per accepted write, before its `OK`,
 *  on the ingest's callback thread: keep it cheap. A throw counts as false.
 * @param searchIsFilterLocal Whether a NEG-OPEN filter's NIP-50 `search` only narrows the set its
 *  other fields select, by facts in each event itself (its content, its tags, a label the store
 *  keeps per event) or by stored state whose writes [writeIsFilterLocal] already answers false
 *  for (a trust view built from follow lists: `include:spam`, `observer:<hex>`), and never makes
 *  the set or its order depend on other writes: no relevance over the whole corpus cut to a
 *  `limit`, no ranking by others' state, no approximate top-k. True: a cached snapshot of that
 *  filter is judged by its other fields exactly as a filter without `search` is (what a write may
 *  match, supersede or delete). False: any accepted write may change its set, and drops it, as
 *  for every search before this hook. Decided per filter; one filter of a snapshot that is not
 *  local is enough for every write to drop it. `null`: true for every filter on Quartz's SQLite
 *  `EventStore`, whose snapshot of a search is each event's own FTS match cut to `limit` by
 *  `created_at` (its REQs rank by bm25, its NEG-OPEN sets do not), and false for every filter on
 *  any other store, a wrapper of it included. Called when a NEG-OPEN of the filter arrives, once
 *  per search filter, on the opener's coroutine, never per write: keep it cheap. A throw counts
 *  as false.
 */
@OptIn(ExperimentalAtomicApi::class)
class LiveEventStore(
    private val store: IEventStore,
    private val ingest: EventIngest,
    val maxHeldBeforeEose: Int,
    writeIsFilterLocal: ((Event) -> Boolean)?,
    searchIsFilterLocal: ((Filter) -> Boolean)?,
) : LiveSubscriptionBackend {
    constructor(store: IEventStore, ingest: EventIngest) : this(store, ingest, DEFAULT_MAX_HELD_BEFORE_EOSE)

    constructor(store: IEventStore, ingest: EventIngest, maxHeldBeforeEose: Int) : this(store, ingest, maxHeldBeforeEose, null)

    constructor(
        store: IEventStore,
        ingest: EventIngest,
        maxHeldBeforeEose: Int,
        writeIsFilterLocal: ((Event) -> Boolean)?,
    ) : this(store, ingest, maxHeldBeforeEose, writeIsFilterLocal, null)

    init {
        require(maxHeldBeforeEose >= 0) { "maxHeldBeforeEose must not be negative: $maxHeldBeforeEose" }
    }

    private val writeIsFilterLocal: (Event) -> Boolean = writeIsFilterLocal ?: if (isQuartzSqliteStore(store)) EVERY_WRITE else NO_WRITE

    private val searchIsFilterLocal: (Filter) -> Boolean = searchIsFilterLocal ?: if (isQuartzSqliteStore(store)) EVERY_SEARCH else NO_SEARCH

    /**
     * Whether a live event is held to a filter's `search` here. Only for Quartz's SQLite store,
     * whose reading of a search is known; any other store's is its own (it may rank by meaning, not
     * words), so its searches keep receiving every event the filter's other fields match.
     */
    private val searchesLiveText = isQuartzSqliteStore(store)

    /**
     * Subscriptions whose connection declares no [FanoutExecutor]: matched and delivered on
     * the thread that accepted the event, as before executors existed.
     */
    private val unpartitioned = Partition(null)

    /**
     * One partition per [FanoutExecutor] that holds subscriptions, copy-on-write. There are
     * as many as the relay has delivery threads (one per event loop), so a linear scan finds
     * an executor's partition and a fan-out visits each once.
     */
    private val partitions = AtomicReference<Array<Partition>>(emptyArray())

    /** Ids handed to [ingest] whose fan-out has not been handed out yet; see [settle]. */
    private val inFlight = InFlightIds()

    /**
     * Whether the `OK` of an ephemeral event (kinds 20000-29999) says how many subscriptions it
     * matched; see [ephemeralListeners]. Off by default.
     */
    @Volatile
    var reportEphemeralListeners: Boolean = false

    /** Live subscriptions registered right now: open REQs, including ones still replaying. */
    val liveSubscriptionCount: Int
        get() {
            var n = unpartitioned.index.size()
            for (partition in partitions.load()) n += partition.index.size()
            return n
        }

    /** For tests: whether [subscription] still dedupes its live events against its replay. */
    internal fun dedupesLive(subscription: LiveSubscription): Boolean = (subscription as LiveSub).seen != null

    /**
     * The subscriptions one executor delivers, in their own [FilterIndex], so a fan-out
     * probes each partition's index and never builds a relay-wide candidate set.
     */
    private class Partition(
        val executor: FanoutExecutor?,
    ) {
        val index = FilterIndex<LiveSub>()

        /**
         * Subscriptions this executor partition holds, counted so the last one out can
         * retire it; -1 once retired, after which [joinPartition] makes a fresh one.
         */
        val members = AtomicInt(0)
    }

    /**
     * One live REQ subscription, and the handle [openSubscription] returns. Carries the
     * filters (for the post-index `match` re-check needed for negative constraints like
     * `since` / `until` / `tagsAll`) and the [listener] the fan-out delivers into, with the
     * event's pre-serialized wire body (memoized once per fanout across all matching
     * subscribers). Identity-keyed inside [FilterIndex]. After EOSE this, the listener and
     * the index entries are all a subscription keeps: no coroutine, no dedupe set.
     */
    private inner class LiveSub(
        val filters: List<Filter>,
        val partition: Partition,
        val listener: LiveListener,
        /** Who asked, for the replay; dropped once it ran. */
        private var ctx: RequestContext?,
    ) : LiveSubscription {
        /** The replay's dedupe set until [settle] proves nothing can arrive twice; then null. */
        @Volatile
        var seen: SeenIds? = SeenIds()

        /**
         * Cleared on unregister. A fan-out matches against an index snapshot taken when the
         * event was accepted, which can still hold a subscription closed since.
         */
        @Volatile
        var active = true

        /** Each filter's `search` as asked of a live event, by index; null when no filter has one to ask. */
        private val searches: Array<LiveSearch?>? =
            if (!searchesLiveText || filters.none { it.search != null }) {
                null
            } else {
                Array(filters.size) { LiveSearch.of(filters[it].search) }
            }

        /**
         * Whether a filter matches the event of [body], its `search` included: `Filter.match` reads
         * every other field, so alone it sent a search REQ each new event of its kinds.
         */
        fun matches(body: SharedBody): Boolean {
            val searches = searches ?: return filters.any { it.match(body.event) }
            for (i in filters.indices) {
                if (filters[i].match(body.event) && searches[i]?.matches(body.words) != false) return true
            }
            return false
        }

        /** Guards [gate] and [held]: claimed by the delivery thread and, without an executor, the replay's. */
        private val holdLock = SpinLock()

        /**
         * [HOLDING] until the replay's EOSE (or the cap) asks to forward, then [FORWARDING], then
         * [OPEN], and never back. Written under [holdLock]; volatile so [offer] reads [OPEN] without
         * it, which is every live delivery after EOSE. [OPEN] from the start when nothing may be held.
         */
        @Volatile
        private var gate = if (maxHeldBeforeEose == 0) OPEN else HOLDING

        /** Live events accepted while the gate was not [OPEN], in acceptance order; allocated on the first. */
        private var held: ArrayList<SharedBody>? = null

        /**
         * A matching live event: held while the replay runs (see [openGate]), forwarded otherwise.
         * Not deduped against the replay when held: the replay claims every stored row first, so
         * an event in both is sent BEFORE EOSE, as the stored answer, and its held copy is dropped.
         */
        fun offer(body: SharedBody) {
            // The live tail's path: the gate opens once and stays open, and it opens only after
            // everything held has gone out, so nothing held can be overtaken from here.
            if (gate == OPEN) return forward(body)
            var heldCount = 0
            val heldIt =
                holdLock.locked {
                    if (gate == OPEN) {
                        false
                    } else {
                        val list = held ?: ArrayList<SharedBody>().also { held = it }
                        list.add(body)
                        if (gate == HOLDING && list.size > maxHeldBeforeEose) heldCount = list.size
                        true
                    }
                }
            if (!heldIt) {
                forward(body)
            } else if (heldCount > 0) {
                Log.d(TAG) { "a REQ held $heldCount live events before its EOSE; forwarding them ahead of it" }
                openGate()
            }
        }

        private fun forward(body: SharedBody) {
            val event = body.event
            val dedupe = seen
            if (dedupe != null) {
                if (!dedupe.firstSighting(event.id)) return
                if (dedupe.drained) seen = null
            }
            listener.onLive(event, body.get())
        }

        /**
         * Forwards what [offer] held, in order, then lets live events straight through. Runs where
         * live delivery runs: on the executor, queued behind every fan-out task already there, or
         * on the replay's thread for a connection without one. One caller drains; a second (the cap
         * and EOSE racing) returns at once, and whatever arrives meanwhile joins the drain, so no
         * event can overtake one held before it. Before [settle], so held events still dedupe
         * against the whole replay.
         */
        fun openGate() {
            holdLock.locked {
                if (gate != HOLDING) return
                gate = FORWARDING
            }
            while (true) {
                val batch =
                    holdLock.locked {
                        val list = held
                        held = null
                        if (list == null) gate = OPEN
                        list
                    } ?: return
                for (body in batch) {
                    if (!active) continue
                    try {
                        forward(body)
                    } catch (e: Exception) {
                        Log.w(TAG, "a live listener threw", e)
                    }
                }
            }
        }

        /**
         * Opens the gate at once when the replay ended with nothing held, so the common REQ costs
         * no task on its executor; false when something is held and [openGate] must forward it.
         * Safe off the executor: a fan-out task still queued there finds the gate open and
         * forwards straight away, with nothing held ahead of it to overtake.
         */
        fun openIfNothingHeld(): Boolean =
            holdLock.locked {
                when {
                    gate != HOLDING -> {
                        true
                    }

                    held == null -> {
                        gate = OPEN
                        true
                    }

                    else -> {
                        false
                    }
                }
            }

        fun settle(keep: HashSet<String>?) {
            if (seen?.settle(keep) == true) seen = null
        }

        /** A kept [id] left [inFlight]: every live delivery it was going to get has run. */
        fun release(id: String) {
            if (seen?.release(id) == true) seen = null
        }

        override suspend fun replayRaw(
            onEachStored: (RawEvent) -> Unit,
            onEose: () -> Unit,
        ) = replayWith(onEose) { seen, job ->
            store.rawQuery(filters) { raw ->
                stopIfClosed(job)
                if (seen.firstSighting(raw.id)) onEachStored(raw)
            }
        }

        override suspend fun replay(
            onEach: (Event) -> Unit,
            onEose: () -> Unit,
        ) = replayWith(onEose) { seen, job ->
            store.query<Event>(filters) { event ->
                stopIfClosed(job)
                if (seen.firstSighting(event.id)) onEach(event)
            }
        }

        /**
         * Ends the replay at this row when the subscription was cancelled or its coroutine was: a
         * store's cursor loop has no suspension point of its own, so a closed `{}` REQ would
         * otherwise hold a reader connection for a scan of the whole database.
         */
        private fun stopIfClosed(job: Job?) {
            if (!active) throw ReplayStopped()
            job?.ensureActive()
        }

        /**
         * The index registered *before* the replay starts (otherwise an event accepted
         * mid-replay would slip past the live path entirely — same race the previous
         * SharedFlow-based implementation closed with `onSubscription`), and [SeenIds]
         * bridges the two paths: each claims ids there and only the first claim delivers,
         * and after EOSE [settle] drops the set so every live event forwards.
         *
         * What the live path accepted meanwhile is held until [onEose] has run, then
         * [openGate] forwards it. Before that, a REQ for `limit:1` could get every event
         * accepted during a slow replay ahead of its one stored row and its EOSE, and a
         * client cannot tell those frames from the stored answer.
         */
        private suspend inline fun replayWith(
            onEose: () -> Unit,
            crossinline rows: suspend (SeenIds, Job?) -> Unit,
        ) {
            val ctx = ctx ?: throw IllegalStateException("a subscription replays once")
            this.ctx = null
            try {
                drainFtsIfSearching(filters)
                val seen = seen ?: throw IllegalStateException("a subscription replays once")
                val job = currentCoroutineContext()[Job]
                withCallerIdentity(ctx.authenticatedUsers) { rows(seen, job) }
                onEose()
                if (!openIfNothingHeld()) {
                    val executor = partition.executor
                    if (executor == null || !post(executor) { openGate() }) openGate()
                }
                settle(this)
            } catch (_: ReplayStopped) {
                // [cancel] already unregistered it, and nobody is left to send an EOSE to.
            } catch (e: Throwable) {
                cancel()
                throw e
            }
        }

        override fun cancel() = unregister(this)
    }

    /** Unwinds a store's row loop once its subscription is cancelled; a cancellation, so a store does not report it as its failure. */
    private class ReplayStopped : CancellationException("the subscription was closed")

    /**
     * An event's wire JSON, serialized at most once per fan-out by whichever delivery
     * thread first needs it. Every subscription, on every executor, gets the same [String]
     * instance ([com.vitorpamplona.quartz.nip01Core.relay.server.LiveFrameSink] promises it):
     * a thread that loses the race drops its copy and takes the winner's.
     */
    private class SharedBody(
        val event: Event,
    ) {
        private val json = AtomicReference<String?>(null)

        /** The words a live `search` is asked of, split at most a few times per fan-out; see [LiveSearch.wordsOf]. */
        val words: List<String>? by lazy(LazyThreadSafetyMode.PUBLICATION) { LiveSearch.wordsOf(event) }

        fun get(): String = json.load() ?: event.toJson().let { if (json.compareAndSet(null, it)) it else json.load()!! }
    }

    /** A spin lock for critical sections a few hash operations long; `inline`, so no closure. */
    private class SpinLock {
        private val lock = AtomicBoolean(false)

        inline fun <R> locked(block: () -> R): R {
            while (lock.exchange(true)) {
                while (lock.load()) { }
            }
            try {
                return block()
            } finally {
                lock.store(false)
            }
        }
    }

    /**
     * Replay-dedupe set for one REQ. Until EOSE both the historical replay
     * and the concurrent live path claim each id here with [firstSighting]
     * and only the first claim delivers, whichever path gets there first:
     * an event accepted mid-replay may reach the live path before the
     * replay's snapshot reads it, or after.
     *
     * At EOSE the set can't simply be dropped: an event the replay read
     * may have been committed while its fan-out had not been handed out
     * yet, or (with a [FanoutExecutor]) was handed out but not run. So
     * [settle] keeps only the replayed ids still in flight, after every
     * fan-out already queued for this subscription has run, and each of
     * those is consumed by its one live delivery. Usually nothing is in
     * flight and the set is dropped whole.
     *
     * Claimed from both the replay coroutine and the fan-out thread, so
     * every access takes a tiny spin lock — [SpinLock.locked] is `inline`,
     * so the per-row `firstSighting` calls allocate no closure. The
     * backing `HashSet` is created empty up front (so the
     * register-before-replay race guarantee holds) but the JVM defers its
     * table allocation to the first `add`, so a zero-row replay costs only
     * the empty set object, not a sized table. It MUST stay a mutable set
     * under a lock, never a copy-on-add immutable set — `set + id` per row
     * made large replays O(n²).
     */
    private class SeenIds {
        private val lock = SpinLock()
        private var ids: HashSet<String>? = HashSet()
        private var settled = false

        /** Settled with nothing left to dedupe: the owner can drop this set. */
        @Volatile
        var drained = false
            private set

        /** True the first time [id] is seen, and for every id [settle] did not keep. */
        fun firstSighting(id: String): Boolean =
            lock.locked {
                val set = ids
                when {
                    set == null -> {
                        true
                    }

                    !settled -> {
                        set.add(id)
                    }

                    else -> {
                        val replayed = set.remove(id)
                        if (set.isEmpty()) drain()
                        !replayed
                    }
                }
            }

        /** The ids in both this set and [inFlight]: the only ones a live delivery can repeat. */
        fun intersect(inFlight: Set<String>): HashSet<String>? =
            lock.locked {
                val set = ids ?: return@locked null
                val out = HashSet<String>()
                if (inFlight.size <= set.size) {
                    for (id in inFlight) if (id in set) out.add(id)
                } else {
                    for (id in set) if (id in inFlight) out.add(id)
                }
                out
            }

        /** Keeps only [keep] from now on; true when that leaves nothing to dedupe. */
        fun settle(keep: HashSet<String>?): Boolean =
            lock.locked {
                settled = true
                ids = if (keep.isNullOrEmpty()) null else keep
                if (ids == null) drain()
                drained
            }

        /** Stops keeping [id]; true when that leaves nothing to dedupe. */
        fun release(id: String): Boolean =
            lock.locked {
                val set = ids
                if (set != null && set.remove(id) && set.isEmpty()) drain()
                drained
            }

        private fun drain() {
            ids = null
            drained = true
        }
    }

    /**
     * Ids submitted to [ingest] whose fan-out has not been handed out yet — written before the
     * submit, cleared after the fan-out. An event the store has committed but not yet fanned
     * out is always in here, which is what lets [settle] drop a replay's dedupe set safely.
     * Counted, since two connections can submit the same id at once.
     *
     * Every publish takes this lock twice, from any connection's thread, so it is a
     * [PlatformLock] that parks its waiters: a spin lock here convoys the way the relay
     * client's did (see [PlatformLock]). [SeenIds]' short spin lock may nest inside it,
     * never the reverse.
     */
    private class InFlightIds {
        private val lock = PlatformLock()
        private val counts = HashMap<String, Int>()

        /**
         * Subscriptions whose [settle] kept an id, released when its last submission leaves:
         * an id that never fans out (a resent duplicate, a failed write) must not pin a dedupe
         * set for the subscription's whole life. Empty unless a replay ended mid-publish.
         */
        private val waiters = HashMap<String, ArrayList<LiveSub>>()

        fun add(id: String) {
            lock.withLock { counts[id] = (counts[id] ?: 0) + 1 }
        }

        /** Drops one submission of [id]; once none is left, returns the subscriptions waiting on it. */
        fun remove(id: String): List<LiveSub>? =
            lock.withLock {
                val n = counts[id] ?: return@withLock null
                if (n > 1) {
                    counts[id] = n - 1
                    null
                } else {
                    counts.remove(id)
                    if (waiters.isEmpty()) null else waiters.remove(id)
                }
            }

        /**
         * Runs [install] with the ids of [seen] still in flight, each now waited on by [sub].
         * Under the lock, so none of them can leave before [install] has put the kept set
         * in place (or queued it on the subscription's executor, ahead of any release).
         */
        inline fun settle(
            sub: LiveSub,
            seen: SeenIds,
            install: (HashSet<String>?) -> Unit,
        ) {
            lock.withLock {
                val keep = if (counts.isEmpty()) null else seen.intersect(counts.keys)
                keep?.forEach { id -> waiters.getOrPut(id) { ArrayList(2) }.add(sub) }
                install(keep)
            }
        }
    }

    /**
     * Fire-and-forget enqueue: hand [event] to the [ingest] and
     * fire [onComplete] once the writer's batch has a per-row
     * decision, which the ingest reports only after the write is
     * durable. On `Accepted` the live stream is then fanned out via
     * [FilterIndex] so subscribers see the event: after [onComplete]
     * returns, so the publisher's OK never waits for live delivery.
     * Suspends only when the ingest queue is full (backpressure).
     */
    override suspend fun submit(
        event: Event,
        onComplete: (IEventStore.InsertOutcome) -> Unit,
    ) = submit(event, skipVerify = false, onComplete = onComplete)

    /**
     * [submit] variant for locally-originated traffic (mirror/sync
     * workers rather than client connections). [skipVerify] exempts
     * this event from the [ingest]'s signature-verification hook —
     * the relay-to-relay trust model: set it only for events streamed
     * from a configured upstream relay that already verified them.
     * Accepted events fan out to live subscribers exactly like a
     * client publish.
     */
    suspend fun submit(
        event: Event,
        skipVerify: Boolean,
        onComplete: (IEventStore.InsertOutcome) -> Unit,
    ) = submit(event, skipVerify, verdictFirst = true, onComplete)

    /**
     * [verdictFirst] runs [onComplete] before the fan-out (a publisher's OK); false runs it
     * after, so a caller that awaits it finds the event already with inline subscribers.
     */
    private suspend fun submit(
        event: Event,
        skipVerify: Boolean,
        verdictFirst: Boolean,
        onComplete: (IEventStore.InsertOutcome) -> Unit,
    ) {
        inFlight.add(event.id)
        try {
            ingest.submit(event, skipVerify) { outcome ->
                try {
                    val accepted = outcome is IEventStore.InsertOutcome.Accepted
                    // Before the OK: an open after it must not be served a snapshot without this write.
                    if (accepted) snapshots.onAccepted(event, isFilterLocal(event))
                    if (verdictFirst) {
                        // The ingest only calls back once the write is durable, and the
                        // publisher's OK need not wait for live delivery.
                        try {
                            onComplete(outcome)
                        } finally {
                            if (accepted) fanout(event)
                        }
                    } else {
                        try {
                            if (accepted) fanout(event)
                        } finally {
                            onComplete(outcome)
                        }
                    }
                } finally {
                    leave(event.id)
                }
            }
        } catch (e: CancellationException) {
            // A cancelled `Channel.send` may already have handed the event over, and then its
            // callback still runs and leaves. Leaving here too would let a replay that reads
            // the committed event stop deduping before its fan-out. When the event was not
            // handed over, the id stays in flight for good: a few bytes, and a REQ that
            // replays a stored copy of it keeps deduping that one id.
            throw e
        } catch (e: Throwable) {
            leave(event.id)
            throw e
        }
    }

    private fun isFilterLocal(event: Event): Boolean =
        try {
            writeIsFilterLocal(event)
        } catch (e: Exception) {
            Log.w(TAG, "writeIsFilterLocal threw; dropping every cached negentropy snapshot", e)
            false
        }

    /** [searchIsFilterLocal], once per search filter of a NEG-OPEN the cache does not hold. */
    private fun isSearchLocal(filter: Filter): Boolean =
        try {
            searchIsFilterLocal(filter)
        } catch (e: Exception) {
            Log.w(TAG, "searchIsFilterLocal threw; any write will drop this negentropy snapshot", e)
            false
        }

    /** One submission of [id] is done; releases the subscriptions that kept it once none is left. */
    private fun leave(id: String) {
        val waiting = inFlight.remove(id) ?: return
        for (sub in waiting) {
            val executor = sub.partition.executor
            if (executor == null || !post(executor) { sub.release(id) }) sub.release(id)
        }
    }

    /** Queues [task] on [executor]; false (logged) when the executor refuses it. */
    private fun post(
        executor: FanoutExecutor,
        task: () -> Unit,
    ): Boolean =
        try {
            executor.execute(task)
            true
        } catch (e: Exception) {
            Log.w(TAG, "fan-out executor refused a task", e)
            false
        }

    /**
     * Suspending insert kept for callers that don't care about
     * pipelining (tests, scripted paths). Routes through the same
     * [ingest] as [submit] so the batch write path is exercised
     * even by tests that prefer a sequential `insert` API.
     * Throws on rejection so callers can `try` around it the way the
     * old API did. Returns once subscribers without an executor have
     * the event, as it did before publishers' OKs moved ahead of the
     * fan-out.
     */
    suspend fun insert(event: Event) {
        val done = CompletableDeferred<Unit>()
        submit(event, skipVerify = false, verdictFirst = false) { outcome ->
            when (outcome) {
                IEventStore.InsertOutcome.Accepted -> {
                    done.complete(Unit)
                }

                is IEventStore.InsertOutcome.Rejected -> {
                    done.completeExceptionally(IllegalStateException(outcome.reason))
                }

                is IEventStore.InsertOutcome.Failed -> {
                    done.completeExceptionally(IllegalStateException(outcome.reason))
                }
            }
        }
        done.await()
    }

    /**
     * Live fanout for an accepted event, on the [ingest] callback, after
     * the publisher's `onComplete`.
     *
     * Subscriptions without an executor are matched and delivered right
     * here, as always: each `deliver` must be cheap (typically a `trySend`
     * to a per-connection outbound queue), since a slow one blocks the
     * batch writer. Each executor partition only gets its index probed:
     * when it holds a possible match, the executor gets one task with the
     * event and that index's snapshot as of now, and matches and delivers
     * on its own thread. A subscription opened after this point is not in
     * the snapshot (its replay reads the event, which is already stored).
     *
     * The index returns a super-set; `Filter.match` enforces negative
     * constraints. The wire body is serialized at most once for this event
     * across every partition — the old path re-serialized the whole event
     * per matching subscriber, so a note landing in N live feeds paid N
     * identical Jackson passes — and lazily, so a fanout that matches
     * nothing (the index over-approximates) serializes nothing.
     */
    private fun fanout(event: Event) {
        var body: SharedBody? = null
        val local = unpartitioned.index.candidatesFor(event)
        if (local.isNotEmpty()) {
            body = SharedBody(event)
            deliver(local, event, body)
        }
        for (partition in partitions.load()) {
            val snapshot = partition.index.snapshot()
            if (!snapshot.hasCandidates(event)) continue
            val shared = body ?: SharedBody(event).also { body = it }
            // An executor shutting down must not cost the other partitions their delivery.
            post(partition.executor!!) { deliver(snapshot.candidatesFor(event), event, shared) }
        }
    }

    /**
     * The open REQs whose filters match [event], when [reportEphemeralListeners] is on and it is
     * ephemeral. Matches, not deliveries: an executor delivers later, and a connection's policy may
     * still withhold the event.
     */
    override fun ephemeralListeners(event: Event): Int? {
        if (!reportEphemeralListeners || !event.kind.isEphemeral()) return null
        var listeners = matching(unpartitioned.index.candidatesFor(event), event)
        for (partition in partitions.load()) listeners += matching(partition.index.candidatesFor(event), event)
        return listeners
    }

    private fun matching(
        candidates: Set<LiveSub>,
        event: Event,
    ): Int = candidates.count { sub -> sub.active && sub.filters.any { it.match(event) } }

    private fun deliver(
        candidates: Set<LiveSub>,
        event: Event,
        body: SharedBody,
    ) {
        for (sub in candidates) {
            if (sub.active && sub.matches(body)) {
                // One failing listener must not cost the rest of the fan-out the event.
                try {
                    sub.offer(body)
                } catch (e: Exception) {
                    Log.w(TAG, "a live listener threw", e)
                }
            }
        }
    }

    /**
     * Registers [filters] in the partition of the connection's executor (the [unpartitioned] one
     * when it has none) and returns the subscription. Complete once this returns: an event accepted
     * from then on reaches it.
     */
    private fun register(
        ctx: RequestContext,
        filters: List<Filter>,
        listener: LiveListener,
    ): LiveSub {
        val executor = ctx.liveExecutor
        val sub = LiveSub(filters, if (executor == null) unpartitioned else joinPartition(executor), listener, ctx)
        sub.partition.index.register(filters, sub)
        return sub
    }

    /** Idempotent. The last subscription out of an executor partition retires it. */
    private fun unregister(sub: LiveSub) {
        sub.active = false
        val partition = sub.partition
        if (!partition.index.remove(sub) || partition.executor == null) return
        if (partition.members.addAndFetch(-1) == 0 && partition.members.compareAndSet(0, -1)) retire(partition)
    }

    /** The live partition for [executor], counting one more member in it; creates it if needed. */
    private fun joinPartition(executor: FanoutExecutor): Partition {
        while (true) {
            val current = partitions.load()
            var found: Partition? = null
            for (p in current) {
                if (p.executor === executor) {
                    found = p
                    break
                }
            }
            if (found == null) {
                val created = Partition(executor)
                created.members.store(1)
                if (partitions.compareAndSet(current, current + created)) {
                    if (current.size + 1 == MANY_PARTITIONS) {
                        Log.w(TAG) { "$MANY_PARTITIONS fan-out executors: share one FanoutExecutor per thread, not one per connection" }
                    }
                    return created
                }
                continue
            }
            val members = found.members.load()
            if (members < 0) {
                // Retired, but still listed: finish dropping it, then make a fresh one.
                retire(found)
                continue
            }
            if (found.members.compareAndSet(members, members + 1)) return found
        }
    }

    private fun retire(partition: Partition) {
        while (true) {
            val current = partitions.load()
            if (current.none { it === partition }) return
            if (partitions.compareAndSet(current, current.filter { it !== partition }.toTypedArray())) return
        }
    }

    /**
     * The replay of [sub] reached EOSE: stop deduping, except for the replayed ids a live
     * delivery can still repeat. Those are the ones in [inFlight] now — committed (so the
     * replay could read them) but not yet fanned out. Every id that has left [inFlight] was
     * handed out before this check; on an executor, the switch is queued behind those tasks,
     * so they still dedupe against the full set.
     */
    private fun settle(sub: LiveSub) {
        val seen = sub.seen ?: return
        val executor = sub.partition.executor
        inFlight.settle(sub, seen) { keep ->
            // An executor that refuses the switch would leave the set claiming every live id
            // for good; switching here instead only risks a repeat from a task it still runs.
            if (executor == null || !post(executor) { sub.settle(keep) }) sub.settle(keep)
        }
    }

    /**
     * Runs [block] with a [StoreQueryContext] carrying the connection's
     * NIP-42-authenticated pubkeys ([users], read once from the [RequestContext]
     * by the caller), so observer-relative stores can read the caller's
     * identity from the coroutine context. Skipped entirely for
     * unauthenticated connections — the element's contract is "present means
     * non-empty".
     */
    private suspend inline fun <R> withCallerIdentity(
        users: Set<String>,
        crossinline block: suspend () -> R,
    ): R =
        if (users.isEmpty()) {
            block()
        } else {
            withContext(StoreQueryContext(users)) { block() }
        }

    /**
     * With deferred FTS, a search query must first drain the catch-up
     * backlog — that keeps NIP-50 results exactly as fresh as the
     * synchronous path (the deferral is invisible to correctness; only
     * publishes stop paying for tokenization). Non-search filters never
     * touch the FTS index and skip this entirely.
     */
    private suspend fun drainFtsIfSearching(filters: List<Filter>) {
        if (!store.needsFtsCatchUp) return
        if (filters.none { !it.search.isNullOrEmpty() }) return
        while (!store.ftsCatchUp()) {
            // Each batch is its own write transaction; loop until caught up.
        }
    }

    /**
     * Registers a REQ without parking a coroutine for its live tail: see
     * [LiveSubscriptionBackend]. Live events reach [onLive] on [RequestContext.liveExecutor]
     * when the connection declares one, else on the thread that accepted the event.
     */
    override fun openSubscription(
        ctx: RequestContext,
        filters: List<Filter>,
        onLive: LiveListener,
    ): LiveSubscription = register(ctx, filters, onLive)

    /**
     * [openSubscription] as one suspending call, for callers of the [SessionBackend]
     * contract: replays, signals EOSE, then suspends until cancelled while live events
     * stream to [onEach].
     */
    override suspend fun query(
        ctx: RequestContext,
        filters: List<Filter>,
        onEach: (Event) -> Unit,
        onEose: () -> Unit,
    ) {
        val sub = register(ctx, filters) { event, _ -> onEach(event) }
        try {
            sub.replay(onEach, onEose)
            // Suspend until the caller's coroutine is cancelled
            // (e.g. NIP-01 CLOSE or connection drop). The `finally`
            // unregisters from the index.
            awaitCancellation()
        } finally {
            sub.cancel()
        }
    }

    /**
     * Zero-decode variant of [query]: the historical replay streams
     * [RawEvent] rows straight from storage (no tags parse, no Event
     * materialization, no re-serialization), while the live path after
     * EOSE is identical to [query]'s. Same registration-before-replay
     * ordering, and the same spin-locked mutable dedupe set — NOT a
     * copy-on-add immutable set, which made giant replays O(n²) (see
     * [SeenIds]).
     */
    override suspend fun queryRaw(
        ctx: RequestContext,
        filters: List<Filter>,
        onEachStored: (RawEvent) -> Unit,
        onEachLive: (Event, String) -> Unit,
        onEose: () -> Unit,
    ) {
        val sub = register(ctx, filters) { event, body -> onEachLive(event, body) }
        try {
            sub.replayRaw(onEachStored, onEose)
            awaitCancellation()
        } finally {
            sub.cancel()
        }
    }

    override suspend fun count(
        ctx: RequestContext,
        filters: List<Filter>,
    ): Int {
        drainFtsIfSearching(filters)
        return withCallerIdentity(ctx.authenticatedUsers) { store.count(filters) }
    }

    /**
     * One-shot snapshot query. Used by NIP-77 negentropy: the server
     * needs the full set of event ids matching the filter at the
     * moment the NEG-OPEN arrives, not a streamed/live result.
     */
    suspend fun snapshotQuery(filter: Filter): List<Event> = store.query(filter)

    /**
     * Multi-filter snapshot. Unions the per-filter results and
     * deduplicates by event id so an event matching N filters is
     * yielded once. Used by NIP-77 NEG-OPEN when the policy stack
     * rewrote the single incoming filter into several.
     */
    suspend fun snapshotQuery(filters: List<Filter>): List<Event> {
        if (filters.size == 1) return snapshotQuery(filters[0])
        val seen = HashSet<String>()
        val merged = ArrayList<Event>()
        for (f in filters) {
            for (e in store.query<Event>(f)) {
                if (seen.add(e.id)) merged += e
            }
        }
        return merged
    }

    /**
     * Lightweight snapshot for NIP-77 negentropy. Returns
     * `(created_at, id)` pairs only — no Event materialisation —
     * matching strfry's `MemoryView` footprint of ~40 B/entry.
     *
     * If [maxEntries] is non-null, the underlying store may return
     * up to `maxEntries + 1` entries; the +1 sentinel lets the
     * caller distinguish "exactly at cap" from "exceeds cap" without
     * scanning past the cap.
     */
    override suspend fun snapshotIdsForNegentropy(
        filters: List<Filter>,
        maxEntries: Int?,
    ): List<IdAndTime> = store.snapshotIdsForNegentropy(filters, maxEntries)

    // ------------------------------------------------------------------
    // NIP-77 snapshot cache
    // ------------------------------------------------------------------

    /**
     * The sealed storages recent NEG-OPENs were served from, by (caller, filters, cap): see
     * [NegentropySnapshotCache] for the bounds, the single flight and the invalidation rules.
     */
    private val snapshots = NegentropySnapshotCache(MAX_SNAPSHOT_SLOTS, MAX_SNAPSHOT_IDS, SNAPSHOT_TTL_SECONDS, ::isSearchLocal)

    /**
     * Quartz's SQLite store answers every caller the same set: it never reads [StoreQueryContext].
     * Its snapshots are cached for everyone, so authenticated mirror peers reconciling one filter
     * share one slot, and its always-current full-set index serves every caller. Any other store,
     * a wrapper of it included, may be observer-relative (STORE-O01): it keeps a snapshot per
     * caller, and an authenticated caller's full set is walked under its lens.
     */
    private val answersEveryCallerAlike = isQuartzSqliteStore(store)

    /**
     * Serves repeated NEG-OPENs of the same filter from one sealed storage while no write
     * that can change its set landed in between, for a few filters at once (routers reconcile
     * many windows; mirror peers one broad filter), and shares one walk between opens that arrive
     * together. Rebuilding on every open costs a full scan + O(n log n) seal that grows with the
     * corpus: relayBench measured 342 ms per identical-set reconcile at 50k events vs strfry's
     * 26 ms off its always-current tree.
     *
     * Without a [RequestContext], the caller is whoever the coroutine's [StoreQueryContext] names,
     * if anyone.
     */
    override suspend fun sealedNegentropyStorage(
        filters: List<Filter>,
        maxEntries: Int,
    ): IStorage? {
        drainFtsIfSearching(filters)
        val users = currentCoroutineContext()[StoreQueryContext]?.authenticatedUsers ?: emptySet()
        return cachedNegentropyStorage(filters, maxEntries, users)
    }

    /**
     * The NEG-OPEN snapshot as the caller sees it: under its [StoreQueryContext], as its REQs and
     * COUNTs are, after draining a deferred FTS backlog for a search filter (STORE-S06), and
     * cached per caller identity. Without it, an observer-gated store answered NEG-OPEN ungated,
     * a search NEG-OPEN missed what the backlog held, and one caller's cached snapshot was handed
     * to the next.
     *
     * [RequestContext.authenticatedUsers] is read once: an AUTH landing mid-open must not build
     * the snapshot as one caller and cache it as another.
     */
    override suspend fun sealedNegentropyStorage(
        ctx: RequestContext,
        filters: List<Filter>,
        maxEntries: Int,
    ): IStorage? {
        drainFtsIfSearching(filters)
        val users = ctx.authenticatedUsers
        return withCallerIdentity(users) { cachedNegentropyStorage(filters, maxEntries, users) }
    }

    private suspend fun cachedNegentropyStorage(
        filters: List<Filter>,
        maxEntries: Int,
        users: Set<String>,
    ): IStorage? {
        // Full-set NEG-OPENs — a single unconstrained filter, the shape
        // relay-relay sync sends by default — are served from the store's
        // always-current index when it maintains one: no scan, no
        // O(n log n) seal, cold or not. `null` falls through to the scan
        // path, which also owns the over-cap NEG-ERR detection. Only for a
        // caller the store answers ungated: an observer-relative store's
        // index of everything is not what it answers an authenticated caller.
        if (filters.size == 1 && filters[0].isEmpty() && (users.isEmpty() || answersEveryCallerAlike)) {
            store.liveNegentropySnapshot(maxEntries)?.let { return it }
        }

        // Keyed by who asks too, unless the store answers everyone alike: an observer-relative
        // store answers each caller its own set.
        val asWho = if (answersEveryCallerAlike) "" else users.joinToString(",")
        val key = filters.joinToString("\u0000") { it.toJson() } + "\u0000cap=$maxEntries\u0000as=" + asWho

        // The store builds it, so one that walks its ids can stream them into the storage.
        return snapshots.getOrBuild(key, filters) { store.sealedNegentropyStorage(filters, maxEntries) }
    }

    companion object {
        /**
         * [LiveEventStore.maxHeldBeforeEose] for the two-argument constructor: pass it to the
         * longer ones to keep that default while setting [writeIsFilterLocal] or
         * `searchIsFilterLocal`.
         */
        const val DEFAULT_MAX_HELD_BEFORE_EOSE = 1_000

        /**
         * Ceiling on how long a cached snapshot may serve NEG-OPENs even
         * with no observed writes — bounds staleness from delete paths
         * this layer can't see (expiry sweeps, admin purges on the store).
         */
        private const val SNAPSHOT_TTL_SECONDS = 30L

        /** Cached NEG-OPEN snapshots: a router's handful of windows, or several peers' filters. */
        private const val MAX_SNAPSHOT_SLOTS = 8

        /**
         * Ids the cached snapshots may hold together, ~80 MB of storage. The newest snapshot stays
         * even when it alone is larger, as the single slot before it did.
         */
        private const val MAX_SNAPSHOT_IDS = 2_000_000L

        private val EVERY_WRITE: (Event) -> Boolean = { true }
        private val NO_WRITE: (Event) -> Boolean = { false }

        private val EVERY_SEARCH: (Filter) -> Boolean = { true }
        private val NO_SEARCH: (Filter) -> Boolean = { false }

        private const val TAG = "LiveEventStore"

        /** [LiveSub]'s gate: live events are held for after EOSE. */
        private const val HOLDING = 0

        /** Draining what was held; events arriving now still queue behind it. */
        private const val FORWARDING = 1

        /** Live events go straight to the listener. */
        private const val OPEN = 2

        /**
         * A relay has one fan-out executor per delivery thread; this many means executors are
         * being made per connection, which turns each fan-out back into a walk.
         */
        private const val MANY_PARTITIONS = 256
    }
}
