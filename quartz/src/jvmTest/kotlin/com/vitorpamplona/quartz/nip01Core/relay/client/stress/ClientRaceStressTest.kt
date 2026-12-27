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
package com.vitorpamplona.quartz.nip01Core.relay.client.stress

import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.EmptyConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolEventOutbox
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolRequests
import com.vitorpamplona.quartz.nip01Core.relay.client.single.basic.BasicRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.testing.SyntheticEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Races between the threads an app and its relays call a client from: each must end in the state the last change asked for. */
class ClientRaceStressTest {
    private val relays = (0 until 8).map { NormalizedRelayUrl("wss://relay$it.example.com/") }
    private val notes = listOf(Filter(kinds = listOf(1)))

    /** Runs [ops] at the same moment, [rounds] times, checking [after] each round. */
    private fun race(
        rounds: Int,
        vararg ops: (round: Int) -> Unit,
        after: (round: Int) -> Unit,
    ) {
        var failure: Throwable? = null
        var round = 0
        val end =
            CyclicBarrier(ops.size) {
                runCatching { after(round) }.onFailure { if (failure == null) failure = it }
                round++
            }
        val start = CyclicBarrier(ops.size)
        ops
            .map { op ->
                thread {
                    for (r in 0 until rounds) {
                        start.await()
                        op(r)
                        end.await()
                    }
                }
            }.forEach { it.join() }
        failure?.let { throw it }
    }

    @Test
    fun oneEventPublishedFromTwoThreadsIsOwedToEveryRelay() {
        val outbox = PoolEventOutbox()
        race(
            20_000,
            { r -> outbox.markAsSending(SyntheticEvents.fakeEvent(r), setOf(relays[0])) },
            { r -> outbox.markAsSending(SyntheticEvents.fakeEvent(r), setOf(relays[1])) },
        ) { r ->
            assertEquals(setOf(relays[0], relays[1]), outbox.pendingRelaysFor(SyntheticEvents.hexId(r)), "round $r")
        }
    }

    @Test
    fun aRepublishRacingTheLastOkIsStillOwed() {
        val outbox = PoolEventOutbox()
        race(
            20_000,
            { r ->
                val id = SyntheticEvents.hexId(r)
                outbox.markAsSending(SyntheticEvents.fakeEvent(r), setOf(relays[0]))
                outbox.newResponse(id, relays[0], true, "")
            },
            { r -> outbox.markAsSending(SyntheticEvents.fakeEvent(r), setOf(relays[1])) },
        ) { r ->
            assertEquals(setOf(relays[1]), outbox.pendingRelaysFor(SyntheticEvents.hexId(r)), "round $r")
        }
    }

    /** The pool drops a relay missing from this set: the socket under an unanswered EVENT closes. */
    @Test
    fun theOutboxKeepsWantingARelayPublishedToDuringASweep() {
        val outbox = PoolEventOutbox()
        race(
            20_000,
            { r ->
                val id = r * 2
                outbox.markAsSending(SyntheticEvents.fakeEvent(id), setOf(relays[0]))
                outbox.newResponse(SyntheticEvents.hexId(id), relays[0], true, "")
            },
            { r -> outbox.markAsSending(SyntheticEvents.fakeEvent(r * 2 + 1), setOf(relays[1])) },
        ) { r ->
            assertTrue(relays[1] in outbox.relays.value, "round $r: ${outbox.relays.value}")
            outbox.newResponse(SyntheticEvents.hexId(r * 2 + 1), relays[1], true, "")
        }
    }

    private class CountedSockets : WebsocketBuilder {
        val open = ConcurrentLinkedQueue<WebSocket>()
        val opened = AtomicInteger()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket =
            object : WebSocket {
                override fun needsReconnect() = false

                override fun connect() {
                    opened.incrementAndGet()
                    open.add(this)
                    out.onOpen(0, false)
                }

                override fun disconnect() {
                    if (open.remove(this)) out.onClosed(1000, "client")
                }

                override fun send(msg: String) = true
            }
    }

    @Test
    fun aDialRacingADisconnectLeavesNoSocketBehind() {
        val sockets = CountedSockets()
        val relay = BasicRelayClient(relays[0], sockets, EmptyConnectionListener)
        relay.connect()
        race(
            50_000,
            { relay.disconnect() },
            { relay.connect() },
            { relay.connect() },
        ) { r ->
            assertTrue(sockets.open.size <= 1, "round $r: ${sockets.open.size} sockets open for one relay")
            assertEquals(relay.isConnected(), sockets.open.size == 1, "round $r")
            relay.connect()
        }
    }

    /** The send report of an older REQ, arriving after a newer one went out, must not replace it. */
    @Test
    fun aLateSendReportDoesNotReplaceTheNewerReq() {
        val pool = PoolRequests()
        val changed = listOf(Filter(kinds = listOf(7)))
        val url = relays[0]
        val sent = mutableListOf<Command>()
        pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(url to notes), null)) { _, cmd -> sent.add(cmd) }
        val first = sent.single()
        // The relay's EOSE lands before the first send is reported, and the filters change.
        runBlocking {
            pool.onIncomingMessage(
                BasicRelayClient(url, CountedSockets(), EmptyConnectionListener),
                EoseMessage("s"),
            )
        }
        pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(url to changed), null)) { _, cmd -> sent.add(cmd) }
        pool.onSent(url, sent.last())
        pool.onSent(url, first)
        runBlocking {
            pool.onIncomingMessage(
                BasicRelayClient(url, CountedSockets(), EmptyConnectionListener),
                EoseMessage("s"),
            )
        }
        pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(url to notes), null)) { _, cmd -> sent.add(cmd) }
        assertEquals(listOf(notes, changed, notes), sent.map { (it as ReqCmd).filters })
    }

    /** One id dropped and taken again from two threads: a relay it ends up wanting must be left with an open REQ. */
    @Test
    fun aResubscribeRacingItsCloseEndsOpenOnTheRelay() {
        val pool = PoolRequests()
        val url = relays[0]
        val other = relays[1]
        val wire = arrayOfNulls<Command>(1)
        val send = { relay: NormalizedRelayUrl, cmd: Command ->
            synchronized(wire) { if (relay == url) wire[0] = cmd }
            pool.onSent(relay, cmd)
        }
        pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(url to notes, other to notes), null), send)
        race(
            20_000,
            { pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(other to notes), null), send) },
            { pool.sendToRelayIfChanged("s", pool.addOrUpdate("s", mapOf(url to notes, other to notes), null), send) },
        ) { r ->
            val wants = pool.getSubscriptionFiltersOrNull("s")?.containsKey(url) == true
            val open = synchronized(wire) { wire[0] !is CloseCmd }
            assertTrue(!wants || open, "round $r: wants the relay, and its last frame there was a CLOSE")
            runBlocking {
                pool.onIncomingMessage(
                    BasicRelayClient(url, CountedSockets(), EmptyConnectionListener),
                    EoseMessage("s"),
                )
            }
        }
    }

    /** A busy app (a subscribe every 50 ms) must not keep a dropped relay from being redialed. */
    @Test
    fun aBusyClientStillRedialsADroppedRelay() {
        val listeners = ConcurrentHashMap<NormalizedRelayUrl, WebSocketListener>()
        val dials = ConcurrentHashMap<NormalizedRelayUrl, AtomicInteger>()
        val builder =
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ) = object : WebSocket {
                    override fun needsReconnect() = false

                    override fun connect() {
                        listeners[url] = out
                        dials.computeIfAbsent(url) { AtomicInteger() }.incrementAndGet()
                        out.onOpen(0, false)
                    }

                    override fun disconnect() = Unit

                    override fun send(msg: String) = true
                }
            }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val client = NostrClient(builder, scope)
        try {
            client.subscribe("dropped", mapOf(relays[0] to notes), null)
            Thread.sleep(500)
            listeners.getValue(relays[0]).onClosed(1006, "gone")
            val until = System.currentTimeMillis() + 10_000
            var i = 0
            while (System.currentTimeMillis() < until && dials.getValue(relays[0]).get() < 2) {
                client.subscribe("busy${i++ % 4}", mapOf(relays[1] to listOf(Filter(kinds = listOf(i)))), null)
                Thread.sleep(50)
            }
            assertEquals(2, dials.getValue(relays[0]).get(), "not redialed in 10 s of steady subscribing")
        } finally {
            client.close()
            scope.cancel()
        }
    }
}
