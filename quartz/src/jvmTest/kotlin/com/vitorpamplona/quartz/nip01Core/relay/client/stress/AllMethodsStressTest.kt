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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.countMerged
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetch
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesFromPool
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesFromPoolWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesResuming
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchByIds
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchEvents
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcileIds
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySyncEvents
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySyncOrFetch
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishStream
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.subscribeEventBatches
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.subscribeEvents
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.fetchAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribe
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribeAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.testing.InProcessRelays
import com.vitorpamplona.quartz.testing.SyntheticEvents
import com.vitorpamplona.quartz.testing.preload
import com.vitorpamplona.quartz.testing.publish
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every public read, live, publish, count and sync method of a client, run at once on one client
 * against a few in-process relays: each call must return exactly what the relays hold, and once all
 * are done nothing may be left registered, on the client or on the relays.
 */
class AllMethodsStressTest {
    private val hub = InProcessRelays()

    /** Hands out the hub's sockets, and can end every open one as a relay restarting does. */
    private inner class DroppingSockets : WebsocketBuilder {
        val live: MutableMap<WebSocket, WebSocketListener> = ConcurrentHashMap()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            val socket = hub.build(url, out)
            live[socket] = out
            return socket
        }

        fun dropAll() {
            val now = live.keys.toList()
            now.forEach {
                live.remove(it)
                it.disconnect()
            }
        }
    }

    private val sockets = DroppingSockets()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val client = NostrClient(sockets, scope)
    private val relays = (0 until 4).map { NormalizedRelayUrl("ws://127.0.0.1:${7800 + it}/") }

    /** Per relay, [STORED] kind-1 events of its own, several per second so page edges split a second. */
    private val stored: Map<NormalizedRelayUrl, List<Event>> =
        relays.withIndex().associate { (r, relay) ->
            relay to List(STORED) { fake(r * 1_000_000 + it + 1, createdAt = 1_000L + it / 3) }
        }

    /** An unsigned event with a hash for an id: the client's dedup keys on an id's first half, as real ids allow. */
    private fun fake(
        seed: Int,
        kind: Int = 1,
        createdAt: Long = seed.toLong(),
    ) = Event(sha256(seed.toString().encodeToByteArray()).toHexKey(), SyntheticEvents.hexId(1), createdAt, kind, emptyArray(), "", "0".repeat(128))

    @Before
    fun quiet() {
        Log.minLevel = LogLevel.ERROR
    }

    @After
    fun close() {
        client.close()
        scope.cancel()
        hub.close()
        Log.minLevel = LogLevel.DEBUG
    }

    private fun preloadAll() = runBlocking { stored.forEach { (relay, events) -> hub.getOrCreate(relay).preload(events) } }

    private fun ids(events: Collection<Event>) = events.mapTo(HashSet()) { it.id }

    private val notes = Filter(kinds = listOf(1))

    /** Each method by name: one call on [relay], checking its own answer. */
    private val methods: List<Pair<String, suspend (NormalizedRelayUrl, Random) -> Unit>> =
        listOf(
            "fetchAll" to { relay, _ ->
                assertEquals(ids(stored.getValue(relay)), ids(client.fetchAll(relay, notes)))
            },
            "fetchAll many relays" to { _, _ ->
                assertEquals(ids(stored.values.flatten()), ids(client.fetchAll(filters = relays.associateWith { listOf(notes) })))
            },
            "fetchFirst" to { relay, rnd ->
                val one = stored.getValue(relay).random(rnd)
                assertEquals(one.id, client.fetchFirst(relay, Filter(ids = listOf(one.id)))?.id)
                assertEquals(null, client.fetchFirst(relay, Filter(kinds = listOf(9999))))
            },
            "fetchAllWithHooks" to { _, _ ->
                val result = client.fetchAllWithHooks(relays.associateWith { listOf(notes) }) { _, _ -> true }
                assertEquals(STORED * relays.size, result.events.size)
                assertTrue(result.stalled.isEmpty())
            },
            "fetchAllPages" to { relay, _ ->
                val got = ArrayList<Event>()
                client.fetchAllPages(relay, listOf(notes), pageSize = 100) { got.add(it) }
                assertEquals(STORED, got.size)
                assertEquals(ids(stored.getValue(relay)), ids(got))
            },
            "fetchAllPagesResuming" to { relay, _ ->
                val got = ArrayList<Event>()
                client.fetchAllPagesResuming(relay, listOf(notes), pageSize = 100) { got.add(it) }
                assertEquals(STORED, got.size)
            },
            "fetchAllPagesFromPool" to { _, _ ->
                val got = AtomicInteger()
                client.fetchAllPagesFromPool(relays.associateWith { listOf(notes) }, pageSize = 200) { _, _ -> got.incrementAndGet() }
                assertEquals(STORED * relays.size, got.get())
            },
            "fetchAllPagesFromPoolWithHooks" to { _, _ ->
                val got = client.fetchAllPagesFromPoolWithHooks(relays.associateWith { listOf(notes) }) { _, _ -> true }
                assertEquals(STORED * relays.size, got.size)
            },
            "fetchByIds" to { relay, rnd ->
                val want = stored.getValue(relay).shuffled(rnd).take(150)
                assertEquals(ids(want), ids(client.fetchByIds(relay, want.map { it.id }, 10_000)))
            },
            "fetchEvents" to { relay, _ -> assertEquals(STORED, client.fetchEvents(relay, notes).toList().size) },
            "fetch" to { relay, _ -> assertEquals(STORED, client.fetch(relay, notes) { }) },
            "fetchAsFlow" to { relay, _ -> assertEquals(STORED, client.fetchAsFlow(relay, notes).last().size) },
            "count" to { relay, _ -> assertEquals(STORED, client.count(relay, notes)?.count) },
            "countMerged" to { _, _ -> assertTrue((client.countMerged(relays, notes)?.count ?: 0) >= STORED) },
            "negentropySync" to { relay, _ ->
                val got = ArrayList<Event>()
                client.negentropySync(relay, notes) { got.add(it) }
                assertEquals(ids(stored.getValue(relay)), ids(got))
            },
            "negentropySyncOrFetch" to { relay, _ ->
                val got = ArrayList<Event>()
                client.negentropySyncOrFetch(relay, notes) { got.add(it) }
                assertEquals(STORED, got.size)
            },
            "negentropySyncEvents" to { relay, _ -> assertEquals(STORED, client.negentropySyncEvents(relay, notes).toList().size) },
            "negentropyReconcileIds" to { relay, _ -> assertEquals(STORED, client.negentropyReconcileIds(relay, notes).needIds.size) },
            "publishAndConfirm" to { _, rnd ->
                val event = fake(rnd.nextInt(100_000_000, Int.MAX_VALUE), kind = 7)
                assertTrue(client.publishAndConfirm(event, relays.toSet()))
            },
            "publishStream" to { relay, rnd ->
                val base = rnd.nextInt(100_000_000, Int.MAX_VALUE - 1000)
                val accepted = AtomicInteger()
                val result =
                    client.publishStream(relay, (0 until 300).map { fake(base + it, kind = 7) }.asFlow(), maxInFlight = 32) { _, r ->
                        if (r.accepted || r.message.startsWith("duplicate")) accepted.incrementAndGet()
                    }
                assertEquals(300, result.answered)
                assertEquals(300, accepted.get())
            },
            "subscribeEvents" to { relay, _ ->
                assertEquals(
                    STORED,
                    client
                        .subscribeEvents(relay, listOf(notes))
                        .take(STORED)
                        .toList()
                        .toSet()
                        .size,
                )
            },
            "subscribeEventBatches" to { relay, _ ->
                var got = 0
                client.subscribeEventBatches(relay, listOf(notes)).first {
                    got += it.size
                    got >= STORED
                }
                assertEquals(STORED, got)
            },
            "subscribeAsFlow" to { relay, _ -> client.subscribeAsFlow(relay, notes).first { it.size == STORED } },
            "subscribe" to { relay, _ ->
                val got = ConcurrentHashMap.newKeySet<String>()
                val sub = client.subscribe(relay, notes) { got.add(it.id) }
                try {
                    withTimeout(20_000) { while (got.size < STORED) delay(5) }
                } finally {
                    sub.close()
                }
            },
        )

    private suspend fun runAll(
        rounds: Int,
        timeoutMs: Long,
    ): List<String> {
        val failures = Collections.synchronizedList(mutableListOf<String>())
        coroutineScope {
            repeat(rounds) { round ->
                methods
                    .mapIndexed { i, (name, call) ->
                        async(Dispatchers.Default) {
                            val rnd = Random(round * 1000 + i)
                            try {
                                withTimeoutOrNull(timeoutMs) {
                                    call(relays[(round + i) % relays.size], rnd)
                                    true
                                } ?: failures.add("$name, round $round: still running after $timeoutMs ms")
                            } catch (e: Throwable) {
                                failures.add("$name, round $round: $e")
                            }
                        }
                    }.awaitAll()
            }
        }
        return failures
    }

    private suspend fun assertNothingLeft() {
        val sizes = client.registrySizes()
        assertEquals(0, sizes.liveRequests, "REQs left registered")
        assertEquals(0, sizes.liveCounts, "COUNTs left registered")
        relays.forEach { assertTrue(client.activeOutboxCache(it).isEmpty(), "events left in the outbox of $it") }
        val dropped = withTimeoutOrNull(5_000) { while (client.availableRelaysFlow().value.isNotEmpty()) delay(20) }
        assertTrue(dropped != null, "relays left in the pool: ${client.availableRelaysFlow().value}")
    }

    @Test
    fun everyMethodAtOnceReturnsWhatTheRelaysHold() =
        runBlocking {
            preloadAll()
            val failures = runAll(rounds = 6, timeoutMs = 30_000)
            assertEquals(emptyList(), failures)
            assertNothingLeft()
        }

    /** Relays drop every connection now and then: calls may fail, but must end, and leave nothing behind. */
    @Test
    fun everyMethodEndsWhileRelaysKeepDropping() =
        runBlocking {
            preloadAll()
            val chaos =
                launch(Dispatchers.Default) {
                    while (true) {
                        delay(250)
                        sockets.dropAll()
                    }
                }
            val failures = runAll(rounds = 3, timeoutMs = 20_000)
            chaos.cancel()
            assertEquals(emptyList(), failures.filter { "still running" in it })
            withTimeoutOrNull(10_000) { while (relays.any { client.activeOutboxCache(it).isNotEmpty() }) delay(50) }
            assertNothingLeft()
        }

    /** Live tails across restarts: an event published while the relay was up or down must reach each tail once it is back. */
    @Test
    fun liveTailsMissNothingAcrossDrops() =
        runBlocking {
            val relay = relays[0]
            val server = hub.getOrCreate(relay)
            val total = 600
            val tails =
                List(4) {
                    val got = ConcurrentHashMap.newKeySet<String>()
                    val job =
                        launch(Dispatchers.Default) {
                            if (it % 2 == 0) {
                                client.subscribeEvents(relay, listOf(notes)).collect { event -> got.add(event.id) }
                            } else {
                                client.subscribeAsFlow(relay, notes).collect { list -> list.forEach { event -> got.add(event.id) } }
                            }
                        }
                    job to got
                }
            delay(200)
            val base = System.currentTimeMillis() / 1000
            repeat(total) {
                server.publish(fake(it + 1, createdAt = base + it / 50))
                if (it % 150 == 149) sockets.dropAll()
                if (it % 10 == 0) delay(10)
            }
            withTimeoutOrNull(15_000) { while (tails.any { it.second.size < total }) delay(50) }
            tails.forEach { it.first.cancel() }
            assertEquals(List(4) { total }, tails.map { it.second.size })
        }

    private companion object {
        const val STORED = 900
    }
}
