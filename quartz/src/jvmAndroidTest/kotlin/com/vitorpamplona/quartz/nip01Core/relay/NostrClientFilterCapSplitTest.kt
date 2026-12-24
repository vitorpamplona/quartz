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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.LimitsPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.RelayLimits
import com.vitorpamplona.quartz.testing.InProcessRelays
import com.vitorpamplona.quartz.testing.SyntheticEvents
import com.vitorpamplona.quartz.testing.preload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A relay that takes at most 3 filters per REQ, against a subscription of 5 filters that cannot be
 * merged: the relay refuses the 5, and the pool sends them again as two REQs of 3 and 2, whose
 * answers reach the subscription as one. Before, the 2 past the cap were dropped and their events
 * never came.
 */
class NostrClientFilterCapSplitTest {
    private val hub = InProcessRelays(defaultPolicy = { LimitsPolicy(RelayLimits(maxFilters = 3)) })
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val client = NostrClient(hub, scope)
    private val url = InProcessRelays.DEFAULT_URL

    @AfterTest
    fun tearDown() {
        client.disconnect()
        scope.cancel()
        hub.close()
    }

    private val corpus = (1..5).map { SyntheticEvents.fakeEvent(idSeed = it, kind = 1000 + it, pubKey = SyntheticEvents.hexId(100 + it)) }

    // Kinds AND authors differ, so no two of these merge into one filter.
    private val filters = corpus.map { Filter(kinds = listOf(it.kind), authors = listOf(it.pubKey)) }

    private val sent = CopyOnWriteArrayList<Command>()

    private val recorder =
        object : RelayConnectionListener {
            override fun onSent(
                relay: IRelayClient,
                cmdStr: String,
                cmd: Command,
                success: Boolean,
            ) {
                if (success) sent.add(cmd)
            }
        }

    @Test
    fun filtersPastTheRelaysCapArriveThroughSiblingReqs() =
        runBlocking {
            hub.getOrCreate(url).preload(corpus)
            client.addConnectionListener(recorder)

            val received = ConcurrentHashMap.newKeySet<String>()
            val eoses = AtomicInteger()
            val loaded = CompletableDeferred<Unit>()
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        received.add(event.id)
                    }

                    override fun onEose(
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        eoses.incrementAndGet()
                        if (received.size == corpus.size) loaded.complete(Unit)
                    }
                }

            client.subscribe("split", mapOf(url to filters), listener)
            withTimeout(10_000) { loaded.await() }
            // Room for a second EOSE, had the parts been reported one by one.
            delay(200)

            assertEquals(corpus.map { it.id }.toSet(), received, "every filter's event arrived")
            assertEquals(1, eoses.get(), "the two REQs answer as one subscription")
            val reqs = sent.filterIsInstance<ReqCmd>()
            assertTrue(reqs.drop(1).all { it.filters.size <= 3 }, "after the refusal no REQ goes over the cap: $reqs")

            client.unsubscribe("split")
            withTimeout(5_000) {
                while (sent.filterIsInstance<CloseCmd>().map { it.subId }.toSet() != reqs.drop(1).map { it.subId }.toSet()) delay(20)
            }
        }
}
