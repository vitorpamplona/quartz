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
package com.vitorpamplona.quartz.nip01Core.relay.client.pool

import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A relay that answers a REQ before the next frame is written (the in-process transport, a relay
 * on the same machine): its EOSE for the first part of a split subscription must not be reported
 * as the whole subscription's while the other parts have not even been written.
 */
class PoolRequestsSplitFastRelayTest {
    private val buzz = NormalizedRelayUrl("wss://ws.communities.buzz.xyz/")

    private class EoseCounter : SubscriptionListener {
        val eoses = mutableListOf<List<Filter>?>()

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            eoses.add(forFilters)
        }
    }

    private fun distinctFilters(n: Int) = (1..n).map { Filter(kinds = listOf(it), authors = listOf(it.toString().padStart(64, '0'))) }

    /** Answers the subscription's own REQ with an EOSE the moment it is written. */
    private inner class FastRelay(
        val pool: PoolRequests,
    ) : IRelayClient {
        override val url = buzz
        val sent = mutableListOf<Command>()

        fun write(cmd: Command) {
            sent.add(cmd)
            if (cmd is ReqCmd && cmd.subId == "big") runBlocking { pool.onIncomingMessage(this@FastRelay, EoseMessage("big")) }
        }

        override fun connect() = Unit

        override fun needsToReconnect() = false

        override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) = Unit

        override fun isConnected() = true

        override fun sendOrConnectAndSync(cmd: Command) = write(cmd)

        override fun sendIfConnected(cmd: Command) = write(cmd)

        override fun disconnect() = Unit
    }

    private fun assertOneEoseOnceEveryPartAnswers(
        pool: PoolRequests,
        relay: FastRelay,
        listener: EoseCounter,
    ) {
        val siblings =
            relay.sent
                .filterIsInstance<ReqCmd>()
                .map { it.subId }
                .filter { it != "big" }
                .distinct()
        assertEquals(1, siblings.size, "${relay.sent}")
        assertEquals(0, listener.eoses.size, "the sibling has not answered yet")
        runBlocking { pool.onIncomingMessage(relay, EoseMessage(siblings.single())) }
        assertEquals(1, listener.eoses.size)
        assertEquals(13, listener.eoses.single()!!.size)
    }

    @Test
    fun aSubscribeOnACappedRelay() {
        val pool = PoolRequests()
        val listener = EoseCounter()
        pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
        val relay = FastRelay(pool)
        pool.onConnecting(buzz)
        pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
        pool.sendToRelayIfChanged("big", setOf(buzz)) { _, cmd -> relay.write(cmd) }
        assertOneEoseOnceEveryPartAnswers(pool, relay, listener)
    }

    @Test
    fun aConnectToACappedRelay() {
        val pool = PoolRequests()
        val listener = EoseCounter()
        pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
        val relay = FastRelay(pool)
        pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
        pool.onConnecting(buzz)
        pool.syncState(buzz) { relay.write(it) }
        assertOneEoseOnceEveryPartAnswers(pool, relay, listener)
    }

    @Test
    fun aCapLearntFromANotice() {
        val pool = PoolRequests()
        val listener = EoseCounter()
        val relay = FastRelay(pool)
        pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
        pool.onConnecting(buzz)
        // The first REQ goes over the cap and is refused by NOTICE, not answered.
        pool.syncState(buzz) { relay.sent.add(it) }
        relay.sent.clear()
        runBlocking { pool.onIncomingMessage(relay, NoticeMessage("invalid message: Invalid message format: REQ contains 13 filters, maximum is 10")) }
        assertOneEoseOnceEveryPartAnswers(pool, relay, listener)
    }
}
