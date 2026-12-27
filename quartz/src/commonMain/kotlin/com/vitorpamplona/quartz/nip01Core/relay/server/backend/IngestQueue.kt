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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RejectionReason
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.availableProcessors
import com.vitorpamplona.quartz.utils.forEachIndexInParallel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.minusAssign
import kotlin.concurrent.atomics.plusAssign
import kotlin.coroutines.CoroutineContext

/**
 * Group-commit writer for incoming EVENT publishes.
 *
 * Submissions from any number of [RelaySession]s land in [incoming].
 * Two pipelined stage coroutines process them: a *verifier* pulls one
 * item to start a batch, greedily drains everything else already
 * queued (up to [maxBatch]) and runs the CPU-bound verify hook across
 * cores; a *writer* forwards each verified batch through
 * [IEventStore.batchInsert] — one writer-mutex acquisition + one
 * BEGIN / COMMIT for the lot. The stages overlap: batch N+1 verifies
 * while batch N commits.
 *
 * Why this lives here: the SQLite event store enforces a single-writer
 * mutex (matching SQLite's own file-level rule), so per-event
 * `useWriter` calls serialise no matter how many publishers we have.
 * Group commit collapses N mutex round-trips into one and lets
 * BEGIN / WAL-append / COMMIT amortise across the batch.
 *
 * OK semantics (NIP-01):
 *  - The OK frame carries the event id, so clients pair replies by
 *    id, not by arrival order. We dispatch each [Submission.onComplete]
 *    as its row resolves; reordering across connections (and on the
 *    same connection) is allowed.
 *  - `OK true` means "accepted by this relay," not "fsynced." Since
 *    the underlying SQLite pool runs `synchronous = OFF` and WAL,
 *    a successful row inside the open transaction is the strongest
 *    guarantee we provide; replying after the batch's COMMIT (which
 *    is what happens in the current implementation) just adds the
 *    in-memory commit cost and keeps the write-failure path simple.
 *
 * Per-row error isolation lives in the store layer (SAVEPOINT in
 * [com.vitorpamplona.quartz.nip01Core.store.sqlite.SQLiteEventStore]).
 * A duplicate, expired event, etc. is a Rejected outcome for that
 * row only.
 *
 * Backpressure: [incoming] is bounded at [capacity]. A flood of
 * EVENTs that outpaces the writer suspends [submit] callers (i.e.
 * the per-connection ingest path) until the writer drains. This
 * propagates back through the WebSocket pump so a slow disk
 * eventually slows the publisher rather than ballooning JVM memory.
 */
@OptIn(ExperimentalAtomicApi::class)
class IngestQueue(
    private val store: IEventStore,
    parentContext: CoroutineContext,
    private val maxBatch: Int = DEFAULT_MAX_BATCH,
    capacity: Int = DEFAULT_CAPACITY,
    /**
     * Optional pre-insert validator. When set, the writer runs each
     * batch through this hook in parallel before opening the SQLite
     * transaction. Events that return `false` skip the insert and are
     * reported as Rejected with [verifyRejectionReason].
     *
     * The intended use is Schnorr signature verification: an event's
     * `verify()` is CPU-bound and parallelisable, so spreading a
     * batch's verifies across [verifyDispatcher] (Default) threads is
     * straight throughput. Hook fires off the WS pump so a single
     * publisher streaming many EVENTs doesn't serialise verify on
     * one connection's read coroutine.
     *
     * Default `null` skips this stage — callers that already verify
     * inside their `IRelayPolicy` chain should leave it null to avoid
     * double-verify.
     */
    private val verify: ((Event) -> Boolean)? = null,
    private val verifyRejectionReason: String = "invalid: bad signature or id",
    /**
     * Fired after each batch's transaction commits and its OKs dispatch.
     * Used to poke deferred maintenance (the FTS catch-up worker) so it
     * runs in the gaps between publishes rather than inside them. Must
     * be cheap and non-suspending — it runs on the writer stage.
     */
    private val onBatchCommitted: (() -> Unit)? = null,
    /**
     * Where the [verify] hook runs, one coroutine per core pulling the next row. The default
     * suits a CPU-bound hook such as a signature check. A hook that blocks (a network or disk
     * lookup) must get an IO-sized dispatcher instead: Default has about one thread per core,
     * so a few blocked hooks would starve every other Default user.
     */
    private val verifyDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : EventIngest {
    /** The constructor before [verifyDispatcher], kept so dependents compiled against it still link. */
    @Deprecated("Use the constructor with verifyDispatcher.", level = DeprecationLevel.HIDDEN)
    constructor(
        store: IEventStore,
        parentContext: CoroutineContext,
        maxBatch: Int = DEFAULT_MAX_BATCH,
        capacity: Int = DEFAULT_CAPACITY,
        verify: ((Event) -> Boolean)? = null,
        verifyRejectionReason: String = "invalid: bad signature or id",
        onBatchCommitted: (() -> Unit)? = null,
    ) : this(store, parentContext, maxBatch, capacity, verify, verifyRejectionReason, onBatchCommitted, Dispatchers.Default)

    /**
     * One outstanding ingest request: the event to insert plus the
     * callback the writer fires once the row's outcome is known.
     * [skipVerify] exempts this row from the [verify] hook — the
     * relay-to-relay trust model: set by local ingestion paths for
     * events streamed from an explicitly configured upstream relay
     * that already verified them (see
     * [com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer.ingest]).
     */
    class Submission(
        val event: Event,
        val skipVerify: Boolean,
        val onComplete: (IEventStore.InsertOutcome) -> Unit,
    )

    /** Submissions accepted but whose outcome hasn't been dispatched yet. */
    private val pending = AtomicInt(0)

    // A submission that never reaches the writer (its send was cancelled while the queue was full,
    // or the queue was cancelled with it buffered) is no longer pending: without this its count
    // leaked, [hasBacklog] stayed true for good, and the FTS catch-up, which yields to a backlog,
    // never ran again.
    private val incoming = Channel<Submission>(capacity) { pending -= 1 }
    private val scope = CoroutineScope(parentContext + SupervisorJob())

    /**
     * True while publishes are queued or mid-batch. Deferred maintenance
     * (the FTS catch-up) checks this to yield the writer connection to
     * publish traffic instead of competing with it.
     */
    override fun hasBacklog(): Boolean = pending.load() > 0

    /**
     * Lazily-launched drain coroutine. We don't start it in `init`
     * because eagerly launching from a server's lazy
     * `LiveEventStore` allocates a Default-dispatcher slot at server
     * construction time — visible to other tests sharing the same
     * `Dispatchers.Default` pool, where it can perturb scheduling
     * for unrelated REQ/EOSE timing. Starting on first `submit`
     * keeps relays that never see an EVENT (read-only sessions,
     * negentropy-only) from paying for the writer at all.
     */
    private val writerStarted = AtomicBoolean(false)

    /**
     * Hand off [event] for insertion. [onComplete] is invoked once
     * with the per-row outcome from the writer batch — exactly once,
     * unless the queue closes mid-flight.
     *
     * Suspends only when [incoming] is full (writer fell behind by
     * [DEFAULT_CAPACITY] events). Otherwise this returns as fast as a
     * channel `send`, freeing the WebSocket pump to read the next
     * frame — that's where the per-connection pipeline win comes
     * from.
     */
    override suspend fun submit(
        event: Event,
        skipVerify: Boolean,
        onComplete: (IEventStore.InsertOutcome) -> Unit,
    ) {
        ensureWriterStarted()
        pending += 1
        // A send that fails (cancelled, or the queue closed) hands the submission to [incoming]'s
        // undelivered-element handler, which takes it off [pending].
        incoming.send(Submission(event, skipVerify, onComplete))
    }

    private fun ensureWriterStarted() {
        if (writerStarted.compareAndSet(expectedValue = false, newValue = true)) {
            scope.launch { verifierLoop() }
            scope.launch { writerLoop() }
        }
    }

    /**
     * One verified batch handed from the verifier stage to the writer
     * stage. `results == null` means no verify hook is configured.
     */
    private class VerifiedBatch(
        val batch: List<Submission>,
        val results: BooleanArray?,
    )

    /**
     * Stage handoff. Capacity 1 makes the two loops a genuine pipeline:
     * the verifier can be checking batch N+1's signatures on the CPU
     * cores while the writer holds the SQLite mutex for batch N —
     * previously the two ran strictly back-to-back, so the writer idled
     * during every verify and the cores idled during every commit.
     * strfry gets the same overlap from its ingester/writer thread
     * split; this closes a measured chunk of the ingest gap against it.
     */
    private val verified = Channel<VerifiedBatch>(1)

    /**
     * Stage 1: collect + verify. Blocks for the first submission,
     * drains greedily up to [maxBatch] so back-to-back publishes
     * coalesce, verifies across cores, and hands the batch downstream.
     */
    private suspend fun verifierLoop() {
        try {
            while (true) {
                val batch = ArrayList<Submission>(maxBatch)
                batch.add(incoming.receive())
                while (batch.size < maxBatch) {
                    val next = incoming.tryReceive().getOrNull() ?: break
                    batch.add(next)
                }
                verified.send(VerifiedBatch(batch, verifyBatch(batch)))
            }
        } catch (_: ClosedReceiveChannelException) {
            // Normal shutdown via close().
            verified.close()
        }
    }

    /** Stage 2: one SQLite transaction per verified batch, then the OKs. */
    private suspend fun writerLoop() {
        try {
            while (true) {
                val next = verified.receive()
                val finalOutcomes = runInsertStage(next.batch, next.results)
                dispatchOutcomes(next.batch, finalOutcomes)
                try {
                    onBatchCommitted?.invoke()
                } catch (e: Exception) {
                    Log.w("IngestQueue", "onBatchCommitted threw", e)
                }
            }
        } catch (_: ClosedReceiveChannelException) {
            // Normal shutdown via close().
        }
    }

    private fun passes(
        event: Event,
        hook: (Event) -> Boolean,
    ): Boolean =
        try {
            hook(event)
        } catch (e: Exception) {
            // Escaping, it ended the verifier: no publish was answered again.
            Log.w("IngestQueue", "The verify hook threw for ${event.id}", e)
            false
        }

    /**
     * Tier 3: per-row verify. Returns `null` when no [verify] hook is
     * configured (skip the stage entirely). Multi-event batches spread
     * across one [verifyDispatcher] worker per core, each taking the next row
     * ([forEachIndexInParallel]); single-event batches short-circuit to a
     * direct call to avoid coroutine-scope overhead. Rows flagged
     * [Submission.skipVerify] (trusted publishers) pass without
     * invoking the hook.
     */
    private suspend fun verifyBatch(batch: List<Submission>): BooleanArray? {
        val hook = verify ?: return null
        if (batch.size == 1) {
            val sub = batch[0]
            return BooleanArray(1) { sub.skipVerify || passes(sub.event, hook) }
        }
        val results = BooleanArray(batch.size) { batch[it].skipVerify }
        if (results.all { it }) return results
        forEachIndexInParallel(batch.size, availableProcessors(), verifyDispatcher) { i ->
            if (!results[i]) results[i] = passes(batch[i].event, hook)
        }
        return results
    }

    /**
     * Run the SQLite transaction for the verified subset of [batch]
     * and stitch outcomes back to a per-batch-index array. Failed
     * verifies pre-mark `Rejected` and skip the insert. A whole-batch
     * commit failure converts every persisted entry to `Failed` with
     * the throw message — the events were good; the store was not.
     */
    private suspend fun runInsertStage(
        batch: List<Submission>,
        verifyResults: BooleanArray?,
    ): Array<IEventStore.InsertOutcome?> {
        val toInsert = ArrayList<Event>(batch.size)
        val insertIndices = ArrayList<Int>(batch.size)
        for (i in batch.indices) {
            if (verifyResults == null || verifyResults[i]) {
                toInsert.add(batch[i].event)
                insertIndices.add(i)
            }
        }

        val insertOutcomes: List<IEventStore.InsertOutcome> =
            if (toInsert.isEmpty()) {
                emptyList()
            } else {
                try {
                    store.batchInsert(toInsert)
                } catch (e: Throwable) {
                    // Shutdown, not a store failure: stop the loop instead of stamping the batch
                    // Failed and carrying on while cancelled. A store's own timeout is a
                    // CancellationException too, and ended the loop, and every publish, for good.
                    currentCoroutineContext().ensureActive()
                    Log.w("IngestQueue") { "batchInsert failed for ${toInsert.size} events: ${e.message}" }
                    val reason = e.message ?: e::class.simpleName ?: RejectionReason.INSERT_FAILED
                    List(toInsert.size) { IEventStore.InsertOutcome.Failed(reason) }
                }
            }

        val finalOutcomes = arrayOfNulls<IEventStore.InsertOutcome>(batch.size)
        for (j in insertIndices.indices) {
            finalOutcomes[insertIndices[j]] =
                insertOutcomes.getOrNull(j) ?: missingOutcome
        }
        if (verifyResults != null) {
            for (i in batch.indices) {
                if (!verifyResults[i]) {
                    finalOutcomes[i] = IEventStore.InsertOutcome.Rejected(verifyRejectionReason)
                }
            }
        }
        return finalOutcomes
    }

    private fun dispatchOutcomes(
        batch: List<Submission>,
        outcomes: Array<IEventStore.InsertOutcome?>,
    ) {
        for (i in batch.indices) {
            val sub = batch[i]
            val outcome = outcomes[i] ?: missingOutcome
            try {
                sub.onComplete(outcome)
            } catch (e: Throwable) {
                // A misbehaving callback must not poison the writer
                // loop; the outcome is delivered best-effort.
                Log.w("IngestQueue") { "onComplete threw: ${e.message}" }
            }
        }
        pending -= batch.size
    }

    /**
     * Stop accepting new submissions and cancel the writer.
     * In-flight submissions whose batch hadn't started yet may never
     * receive their callback — the WebSocket on the other side is
     * also being torn down in that case, so the OK reply has nowhere
     * to go anyway.
     */
    override fun close() {
        incoming.close()
        scope.cancel()
    }

    companion object {
        /**
         * Default for a missing per-row outcome — only reachable on a
         * contract violation (the store returned fewer outcomes than
         * inserts), so the message is informational, not user-facing.
         */
        private val missingOutcome =
            IEventStore.InsertOutcome.Failed("internal error: missing outcome")

        /**
         * Cap per batch. Sized to keep per-batch latency low (each
         * transaction holds the SQLite writer mutex; over-large
         * batches starve other writers and hurt p99 publish latency).
         * 64 events at ~0.2 ms per insert ≈ 13 ms held — well under
         * a perceptible UI tick.
         */
        const val DEFAULT_MAX_BATCH: Int = 64

        /**
         * In-flight cap before [submit] suspends. With ~5–10× group
         * commit speed-up over the single-event path, one batch
         * cycle is on the order of milliseconds, so a 1024-deep
         * queue tolerates short bursts (a publisher dumping a
         * thousand notes) without blocking the WS pump.
         */
        const val DEFAULT_CAPACITY: Int = 1024
    }
}
