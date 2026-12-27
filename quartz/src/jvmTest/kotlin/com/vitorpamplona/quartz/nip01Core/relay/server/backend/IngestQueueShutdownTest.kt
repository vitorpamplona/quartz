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
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * What [IngestQueue] owes a publisher when it stops or its verify hook misbehaves: every submission
 * it took is answered, and no caller stays suspended on a queue nobody drains any more.
 */
class IngestQueueShutdownTest {
    private fun event(n: Int) = Event(n.toString(16).padStart(64, '0'), "1".padStart(64, '0'), 1_000L + n, 1, emptyArray(), "note $n", "0".repeat(128))

    @Test
    fun closeAnswersEverySubmissionAndFreesPublishersWaitingForRoom() =
        runBlocking {
            val store = EventStore(dbName = null)
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val queue =
                IngestQueue(
                    store = store,
                    parentContext = Dispatchers.IO,
                    maxBatch = 2,
                    capacity = 2,
                    verify = {
                        started.countDown()
                        release.await(10, TimeUnit.SECONDS)
                    },
                    verifyDispatcher = Dispatchers.IO,
                )
            val answers = AtomicInteger()
            // Two in the blocked verify batch, two buffered, the rest suspended on a full queue.
            val publishers =
                (1..12).map { n ->
                    async(Dispatchers.IO) {
                        // A submit the closed queue refuses throws, which is an answer too.
                        runCatching { queue.submit(event(n), false) { answers.incrementAndGet() } }
                            .onFailure { answers.incrementAndGet() }
                    }
                }
            started.await(10, TimeUnit.SECONDS)
            Thread.sleep(200)

            queue.close()
            release.countDown()

            assertNotNull(withTimeoutOrNull(5_000) { publishers.awaitAll() }, "publishers stayed suspended after close()")
            val deadline = System.currentTimeMillis() + 5_000
            while (answers.get() < 12 && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertEquals(12, answers.get())
            assertFalse(queue.hasBacklog())
            store.close()
        }

    @Test
    fun aVerifyHookThatThrowsFailsItsEventAndTheQueueGoesOn() =
        runBlocking {
            val store = EventStore(dbName = null)
            val queue =
                IngestQueue(
                    store = store,
                    parentContext = Dispatchers.IO,
                    verify = { if (it.content == "note 1") throw IllegalStateException("lookup down") else true },
                )
            val outcomes = Array(2) { null as IEventStore.InsertOutcome? }
            val done = CountDownLatch(2)
            for (n in 1..2) {
                queue.submit(event(n), false) {
                    outcomes[n - 1] = it
                    done.countDown()
                }
                // Apart, so the second is its own batch.
                Thread.sleep(200)
            }
            done.await(5, TimeUnit.SECONDS)
            assertIs<IEventStore.InsertOutcome.Rejected>(outcomes[0])
            assertEquals(IEventStore.InsertOutcome.Accepted, outcomes[1])
            queue.close()
            store.close()
        }

    /** A closing queue skips the hook to finish sooner; what it did not check must not be stored. */
    @Test
    fun closeNeverStoresAnEventTheHookDidNotPass() =
        runBlocking {
            val stored = AtomicInteger()
            val inner = EventStore(dbName = null)
            val store =
                object : IEventStore by inner {
                    override suspend fun batchInsert(events: List<Event>): List<IEventStore.InsertOutcome> {
                        stored.addAndGet(events.size)
                        return events.map { IEventStore.InsertOutcome.Accepted }
                    }
                }
            val forged = List(400) { event(it) }
            repeat(1_500) { round ->
                val queue =
                    IngestQueue(store, Dispatchers.Default, verify = {
                        Thread.sleep(0, 20_000)
                        false
                    })
                val publisher = async(Dispatchers.Default) { runCatching { forged.forEach { queue.submit(it, false) {} } } }
                Thread.sleep(0, round * 600)
                queue.close()
                publisher.await()
            }
            assertEquals(0, stored.get())
            inner.close()
        }

    @Test
    fun aCommitCallbackThatThrowsDoesNotStopIngest() =
        runBlocking {
            val store = EventStore(dbName = null)
            val queue = IngestQueue(store, Dispatchers.IO, onBatchCommitted = { throw IllegalStateException("maintenance failed") })
            for (n in 1..3) {
                val answer = CompletableDeferred<IEventStore.InsertOutcome>()
                queue.submit(event(n), false) { answer.complete(it) }
                assertEquals(IEventStore.InsertOutcome.Accepted, withTimeoutOrNull(10_000) { answer.await() })
            }
            queue.close()
            store.close()
        }
}
