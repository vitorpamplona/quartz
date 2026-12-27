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
package com.vitorpamplona.quartz.nip01Core.relay

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.KindAllowDenyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.testing.InProcessRelays
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The client closes a relay nothing wants, and a caller may want it again right then. The new
 * connection can be up, with the new command on it, before the end of the old one is reported.
 * That report is about the old connection only.
 */
class ReplacedConnectionLateEndTest {
    private val url = InProcessRelays.DEFAULT_URL
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var hub = InProcessRelays()

    @AfterTest
    fun tearDown() {
        scope.cancel()
        hub.close()
    }

    /**
     * Holds the first socket's end until the second carried a frame starting with [frame], and the
     * second's answers until that end was reported.
     */
    private class LateFirstEnd(
        private val delegate: WebsocketBuilder,
        private val frame: String,
    ) : WebsocketBuilder {
        val dropping = CompletableDeferred<Unit>()
        val framesOnTheSecond = AtomicInteger()
        private val carried = CountDownLatch(1)
        private val firstEnded = CompletableDeferred<Unit>()
        private val built = AtomicInteger()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            if (built.getAndIncrement() == 0) {
                val inner = delegate.build(url, out)
                return object : WebSocket by inner {
                    override fun disconnect() {
                        dropping.complete(Unit)
                        carried.await(5, TimeUnit.SECONDS)
                        inner.disconnect()
                        firstEnded.complete(Unit)
                    }
                }
            }
            val afterTheEnd =
                object : WebSocketListener by out {
                    override suspend fun onMessage(text: String) {
                        firstEnded.await()
                        out.onMessage(text)
                    }
                }
            val inner = delegate.build(url, afterTheEnd)
            return object : WebSocket by inner {
                override fun send(msg: String): Boolean {
                    if (!msg.startsWith(frame)) return inner.send(msg)
                    framesOnTheSecond.incrementAndGet()
                    return inner.send(msg).also { carried.countDown() }
                }
            }
        }
    }

    private class Eoses : SubscriptionListener {
        val count = AtomicInteger()
        val first = CompletableDeferred<Unit>()

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            count.incrementAndGet()
            first.complete(Unit)
        }
    }

    /** Opens a connection, lets go of it, and returns while the client is closing it. */
    private suspend fun NostrClient.openAndLetGo(sockets: LateFirstEnd) {
        val eoses = Eoses()
        subscribe("first", mapOf(url to listOf(Filter(kinds = listOf(1)))), eoses)
        withTimeout(5_000) { eoses.first.await() }
        unsubscribe("first")
        withTimeout(5_000) { sockets.dropping.await() }
    }

    private fun publishResult(): PublishResult =
        runBlocking {
            val sockets = LateFirstEnd(hub, "[\"EVENT\"")
            val client = NostrClient(sockets, scope)
            client.openAndLetGo(sockets)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("published as the old socket closes"))
            client.publishAndCollectResults(event, setOf(url), timeoutInSeconds = 2).getValue(url).also { client.disconnect() }
        }

    @Test
    fun theOkOnTheNewConnectionCounts() {
        val result = publishResult()
        assertTrue(result.accepted, "the relay accepted the event, and the client said \"${result.message}\"")
    }

    @Test
    fun soDoesTheRefusal() {
        val denied: () -> IRelayPolicy = { KindAllowDenyPolicy(deny = setOf(1)) }
        hub.close()
        hub = InProcessRelays(defaultPolicy = denied)
        val result = publishResult()
        assertFalse(result.accepted)
        assertFalse(result.isTransportFailure, "the relay refused the event, and the client said \"${result.message}\"")
    }

    @Test
    fun aSubscriptionOnTheNewConnectionIsAskedAndAnsweredOnce() =
        runBlocking {
            val sockets = LateFirstEnd(hub, "[\"REQ\"")
            val client = NostrClient(sockets, scope)
            client.openAndLetGo(sockets)
            val eoses = Eoses()
            client.subscribe("second", mapOf(url to listOf(Filter(kinds = listOf(1)))), eoses)
            withTimeout(5_000) { eoses.first.await() }
            // Room for a second REQ, and its answer, to show up.
            delay(500)
            assertEquals(1, sockets.framesOnTheSecond.get(), "REQs sent")
            assertEquals(1, eoses.count.get(), "EOSEs delivered")
            client.disconnect()
        }
}
