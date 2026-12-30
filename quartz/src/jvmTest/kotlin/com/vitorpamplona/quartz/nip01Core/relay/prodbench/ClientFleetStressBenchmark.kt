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
package com.vitorpamplona.quartz.nip01Core.relay.prodbench

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventCollector
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/**
 * A client with [RELAYS] relays and [SUBS] live subscriptions, each open on [RELAYS_PER_SUB] of
 * them (an outbox-model follow feed), taking the recorded startup capture with every event
 * delivered [COPIES] times, from different relays. One thread drives every relay, so its CPU time
 * is the client's own work with no contention and no network: what is left once signatures are
 * verified elsewhere.
 *
 * Phases, each the median of [ROUNDS] rounds in one JVM:
 *  - subscribe: opening the subscriptions on relays not connected yet;
 *  - connect: every relay opens, one after the other;
 *  - events: the frames, decoded, deduplicated and dispatched;
 *  - eose: one EOSE per subscription and relay;
 *  - refresh: every subscription moves its `since`, as an app does after EOSE;
 *  - drop: every relay closes, one after the other;
 *  - unsubscribe.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.ClientFleetStressBenchmark" -PrunLoadBenchmark=true -i`
 */
class ClientFleetStressBenchmark {
    companion object {
        const val RELAYS = 500
        const val SUBS = 300
        const val RELAYS_PER_SUB = 100
        const val EVENTS = 20_000
        const val COPIES = 8
        const val ROUNDS = 5
    }

    /** Keeps each relay's current session listener, so the test plays the relay's side. */
    private class FleetSockets : WebsocketBuilder {
        val sessions = ConcurrentHashMap<NormalizedRelayUrl, WebSocketListener>()
        var bytesSent = 0L

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            sessions[url] = out
            return object : WebSocket {
                override fun needsReconnect() = false

                override fun connect() {}

                override fun disconnect() {}

                override fun send(msg: String): Boolean {
                    bytesSent += msg.length
                    return true
                }
            }
        }
    }

    private val threads = ManagementFactory.getThreadMXBean()

    private inline fun cpu(block: () -> Unit): Long {
        val before = threads.currentThreadCpuTime
        block()
        return threads.currentThreadCpuTime - before
    }

    private fun corpus(): List<Event> {
        val stream = javaClass.classLoader!!.getResourceAsStream("nostr_vitor_startup_data.json.gz")!!
        val all = GZIPInputStream(stream).use { OptimizedJsonMapper.fromJsonToEventList(it.readBytes().toString(Charsets.UTF_8)) }
        return all.distinctBy { it.id }.take(EVENTS)
    }

    @Test
    fun fleet() {
        if (System.getProperty("runLoadBenchmark") != "true") return
        val json = corpus().map { it.toJson() }
        val relays = List(RELAYS) { "wss://fleet-relay-$it.example.com".normalizeRelayUrl() }
        val subIds = List(SUBS) { "fleet-subscription-$it" }
        // The relays each subscription is open on, spread so every relay serves several.
        val relaysOf = List(SUBS) { s -> List(RELAYS_PER_SUB) { relays[(s * 7 + it * 5) % RELAYS] } }
        // Copies of one event come from different relays and are spread out in time.
        val frames =
            (0 until COPIES)
                .flatMap { copy ->
                    json.indices.map { i ->
                        val sub = (i * 31) % SUBS
                        relaysOf[sub][(i + copy * 13) % RELAYS_PER_SUB] to "[\"EVENT\",\"${subIds[sub]}\",${json[i]}]"
                    }
                }.let { all ->
                    // Interleave: copy c of event i lands c * 500 events after the first.
                    val order = all.indices.sortedBy { (it % json.size) + (it / json.size) * 500 }
                    order.map { all[it] }
                }

        val phases = LinkedHashMap<String, MutableList<Long>>()

        fun phase(
            name: String,
            block: () -> Unit,
        ) {
            phases.getOrPut(name) { ArrayList() }.add(cpu(block))
        }

        repeat(ROUNDS) {
            val sockets = FleetSockets()
            val client = NostrClient(sockets, decoder = CachingEventDecoder())
            val stats = RelayStats(client)
            val seen = HashSet<String>(EVENTS * 2)
            var unique = 0
            val collector = EventCollector(client) { event, _ -> if (seen.add(event.id)) unique++ }
            var delivered = 0
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        delivered++
                    }
                }

            fun filters(
                s: Int,
                since: Long,
            ) = relaysOf[s].associateWith { listOf(Filter(kinds = listOf(1, 6, 7), since = since), Filter(kinds = listOf(30023), since = since)) }

            phase("subscribe") { subIds.forEachIndexed { s, id -> client.subscribe(id, filters(s, 1L), listener) } }
            phase("connect") { relays.forEach { sockets.sessions[it]?.onOpen(1, false) } }
            phase("events") { runBlocking { frames.forEach { (relay, frame) -> sockets.sessions[relay]!!.onMessage(frame) } } }
            phase("eose") { runBlocking { subIds.forEachIndexed { s, id -> relaysOf[s].forEach { sockets.sessions[it]!!.onMessage("[\"EOSE\",\"$id\"]") } } } }
            phase("refresh") { subIds.forEachIndexed { s, id -> client.subscribe(id, filters(s, 2L), listener) } }
            phase("drop") { relays.forEach { sockets.sessions[it]?.onClosed(1000, "bye") } }
            phase("unsubscribe") { subIds.forEach { client.unsubscribe(it) } }
            check(delivered == frames.size && unique == json.size) { "delivered $delivered of ${frames.size}, unique $unique" }
            collector.destroy()
            stats.destroy()
            client.close()
        }

        println("\n=== $RELAYS relays, $SUBS subs on $RELAYS_PER_SUB each, ${frames.size} frames of ${json.size} events ===")
        val per = mapOf("events" to frames.size, "connect" to RELAYS, "drop" to RELAYS, "eose" to SUBS * RELAYS_PER_SUB, "subscribe" to SUBS, "refresh" to SUBS, "unsubscribe" to SUBS)
        phases.forEach { (name, all) ->
            val ns = all.sorted()[all.size / 2]
            println("  FLEET %-12s %8.1f ms  %,10d ns each".format(name, ns / 1e6, ns / per.getValue(name)))
        }
    }
}
