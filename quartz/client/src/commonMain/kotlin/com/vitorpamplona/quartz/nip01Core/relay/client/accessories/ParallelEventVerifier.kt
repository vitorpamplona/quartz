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
package com.vitorpamplona.quartz.nip01Core.relay.client.accessories

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ioDispatcher
import com.vitorpamplona.quartz.utils.concurrent.sendBlocking
import com.vitorpamplona.quartz.utils.concurrent.threadsCanBlock
import com.vitorpamplona.quartz.utils.forEachIndexInParallel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * Client-side batched Schnorr verification, off the relay receiver coroutine.
 *
 * Today the app verifies every new event INLINE on the per-relay consumer
 * coroutine (`CacheClientConnector` → `LocalCache.justConsume` →
 * `justVerify`): at ~75µs a verify (JVM; several hundred µs on phone cores)
 * a burst of a few thousand events serializes seconds of CPU behind that
 * relay's EOSEs, OKs and live events. Verification is embarrassingly
 * parallel — the relay-server side already exploits that
 * ([com.vitorpamplona.quartz.nip01Core.relay.server.backend.IngestQueue]'s
 * `parallelVerify`) — this is the same batching strategy for the client:
 *
 *  - [submit] is cheap (a channel send) and returns immediately, freeing the
 *    receiver coroutine for the next frame;
 *  - one drain coroutine (on its own view of [ioDispatcher], see [drainDispatcher]) pulls a batch greedily (up to
 *    [maxBatch]), fans the batch's verifies across [Dispatchers.Default],
 *    then dispatches [onVerified]/[onInvalid] in submission order. Nothing
 *    but the pure Schnorr verify ever runs on Default: [preVerified] and the
 *    callbacks are caller code (cache lookups and inserts, which can wait on
 *    locks), so they stay on the drain's IO thread, where a blocked thread
 *    cannot starve the core-sized Default pool. [preVerified] is meant to be
 *    a cheap lookup, so it is evaluated serially before the fan-out; a
 *    single-event batch skips the fan-out and verifies on the drain thread
 *    (batching the fan-out
 *    beats per-event handoff: a per-event channel send measured ~180ns of
 *    overhead each, a 64-batch is ~free — see DispatchStageBenchmark);
 *  - [preVerified] lets the caller short-circuit events it already trusts
 *    (LocalCache-style dedup: an id already consumed doesn't need another
 *    verify) without paying the CPU;
 *  - the submit channel is bounded: a verify backlog beyond [capacity]
 *    makes [send] suspend (and [submit] block) the submitting receiver,
 *    which backpressures the socket instead of growing the heap.
 *
 * Typical wiring (replacing an inline-verify EventCollector):
 * ```
 * val verifier = ParallelEventVerifier(scope, onVerified = { event, relay ->
 *     cache.justConsume(event, relay, wasVerified = true)
 * })
 * val collector = EventCollector(client) { event, relay ->
 *     if (!cache.hasConsumed(event.id)) verifier.submit(event, relay)
 * }
 * ```
 *
 * Ordering note: submission order is preserved END-TO-END for callbacks (the
 * drain loop dispatches each batch in order, batches are sequential), so
 * per-relay, per-subscription arrival order survives the parallel stage.
 */
class ParallelEventVerifier<C>(
    scope: CoroutineScope,
    private val maxBatch: Int = DEFAULT_MAX_BATCH,
    capacity: Int = DEFAULT_CAPACITY,
    private val parallelism: Int = DEFAULT_PARALLELISM,
    private val preVerified: (Event) -> Boolean = { false },
    private val onInvalid: ((Event, C) -> Unit)? = null,
    private val onVerified: (Event, C) -> Unit,
) : AutoCloseable {
    private class Pending<C>(
        val event: Event,
        val context: C,
    )

    // On the web [submit] can't block for backpressure (one thread), so the backlog is unbounded there.
    private val incoming = Channel<Pending<C>>(if (threadsCanBlock) capacity else Channel.UNLIMITED)

    // Written only by the drain coroutine, read from anywhere.
    @Volatile
    var verifiedCount: Long = 0
        private set

    @Volatile
    var invalidCount: Long = 0
        private set

    /**
     * Where the drain runs: a one-thread view of [ioDispatcher] with its own permit. Submitters
     * are usually relay delivery coroutines on [ioDispatcher] itself, and [submit] blocks its
     * thread on a full backlog. On the shared IO pool, 64 such blocked submitters held every IO
     * permit, and the drain, suspended on the Default fan-out, could never resume to take from
     * the backlog: every submitter and the drain waited on each other for good, and the relays'
     * unbounded delivery channels grew behind them. A view of IO does not count against IO's own
     * limit, so the drain always has a thread to resume on.
     */
    private val drainDispatcher = ioDispatcher.limitedParallelism(1)

    private val drainJob =
        scope.launch(drainDispatcher) {
            val batch = ArrayList<Pending<C>>(maxBatch)
            try {
                while (true) {
                    // Block for the first item, then drain greedily so
                    // back-to-back submissions coalesce into one parallel batch.
                    batch.add(incoming.receive())
                    while (batch.size < maxBatch) {
                        val next = incoming.tryReceive().getOrNull() ?: break
                        batch.add(next)
                    }
                    processBatch(batch)
                    batch.clear()
                }
            } catch (_: ClosedReceiveChannelException) {
                // normal shutdown via close()
            } finally {
                // Cancelled (the scope went): a submitter blocked on the full backlog would
                // otherwise stay blocked for good — closing the channel does not wake a send
                // already suspended — holding its thread (a relay reader) and the backlog.
                incoming.cancel()
            }
        }

    /**
     * Hands one event to the verify stage. Returns fast (a channel send);
     * blocks the calling thread only when the verify backlog exceeds the
     * capacity — that is the backpressure path, by design. From a coroutine,
     * prefer [send], which suspends there instead of holding the thread. On the
     * web, whose one thread can't block, the backlog has no limit and this
     * never waits.
     */
    fun submit(
        event: Event,
        context: C,
    ) {
        incoming.sendBlocking(Pending(event, context))
    }

    /**
     * [submit] for callers that can suspend: waits for room in the backlog
     * without blocking a thread. Returns without queuing once the verifier
     * was closed or its scope cancelled.
     */
    suspend fun send(
        event: Event,
        context: C,
    ) {
        try {
            incoming.send(Pending(event, context))
        } catch (_: ClosedSendChannelException) {
            // closed: nothing more is verified
        } catch (e: CancellationException) {
            // The verifier's scope went (the channel was cancelled under the send): nothing more
            // is verified. The caller's own cancellation is rethrown.
            currentCoroutineContext().ensureActive()
        }
    }

    private suspend fun processBatch(batch: List<Pending<C>>) {
        // The caller's dedup check runs here, on the drain thread, so it never
        // occupies a Default worker; only the verifies fan out.
        val results = BooleanArray(batch.size) { preVerified(batch[it].event) }
        if (batch.size == 1) {
            if (!results[0]) results[0] = batch[0].event.verify()
        } else {
            // Up to [parallelism] workers, each taking the next event: fixed per-worker chunks
            // left cores idle behind the slowest chunk (91k/s against 111k/s at batch 256).
            forEachIndexInParallel(batch.size, parallelism, Dispatchers.Default) { i ->
                if (!results[i]) results[i] = batch[i].event.verify()
            }
        }

        // Dispatch in submission order, outside the parallel section.
        for (i in batch.indices) {
            val pending = batch[i]
            try {
                if (results[i]) {
                    verifiedCount++
                    onVerified(pending.event, pending.context)
                } else {
                    invalidCount++
                    onInvalid?.invoke(pending.event, pending.context)
                }
            } catch (e: Throwable) {
                // a misbehaving callback must not kill the drain loop
                Log.w("ParallelEventVerifier", "callback threw for ${pending.event.id}", e)
            }
        }
    }

    /**
     * Stops accepting submissions; the drain loop finishes the batches already
     * queued and ends. Cancelling the [CoroutineScope] passed to the
     * constructor stops everything immediately instead.
     */
    override fun close() {
        incoming.close()
    }

    /** Completed once the drain loop exits (all queued batches dispatched). */
    suspend fun join() = drainJob.join()

    companion object {
        /**
         * Measured sweet spot (see ParallelVerifyBenchmark + the plan doc):
         * the per-batch fork/join barrier costs real throughput at small
         * batches (64 → ~1.2× total speedup; 256 → ~2.2×; 1024 → ~3.2× on 4
         * cores) while batch size bounds callback latency (256 verifies ≈
         * 3ms on a JVM box, ~10ms on a phone). Note the batch only grows
         * when a backlog exists — a light trickle takes the single-event
         * fast path with minimal latency — so this cap matters exactly when
         * throughput matters.
         */
        const val DEFAULT_MAX_BATCH: Int = 256

        /** Submissions in flight before [submit] blocks the caller. */
        const val DEFAULT_CAPACITY: Int = 8192

        /**
         * Verify workers per batch. Dispatchers.Default caps actual CPU
         * parallelism at the core count anyway; workers beyond it just queue,
         * so a fixed value covering common phone/desktop core counts is fine
         * (commonMain has no portable core-count API). Callers that know
         * their hardware can pass an exact value.
         */
        const val DEFAULT_PARALLELISM: Int = 8
    }
}
