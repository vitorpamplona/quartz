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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.LimitsMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Buzz takes at most 10 filters per REQ (NIP-11 `max_filters: 10`, and a NOTICE "REQ contains 13
 * filters, maximum is 10" for a REQ over it). Filters that cannot be merged under the cap used to be
 * dropped; they now go out as sibling REQs of the same logical subscription.
 */
class PoolRequestsFilterSplitTest {
    private val buzz = NormalizedRelayUrl("wss://ws.communities.buzz.xyz/")

    private class RecordingRelayClient(
        override val url: NormalizedRelayUrl,
    ) : IRelayClient {
        val sent = mutableListOf<Command>()

        override fun connect() = Unit

        override fun needsToReconnect() = false

        override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) = Unit

        override fun isConnected() = true

        override fun sendOrConnectAndSync(cmd: Command) {
            sent.add(cmd)
        }

        override fun sendIfConnected(cmd: Command) {
            sent.add(cmd)
        }

        override fun disconnect() = Unit
    }

    private class CountingListener : SubscriptionListener {
        val eoses = mutableListOf<List<Filter>?>()
        val events = mutableListOf<Event>()
        val closes = mutableListOf<String>()

        override fun onClosed(
            message: String,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            closes.add(message)
        }

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            eoses.add(forFilters)
        }

        override suspend fun onEvent(
            event: Event,
            isLive: Boolean,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            events.add(event)
        }
    }

    // No two of these can be merged (kinds AND authors differ), so a cap has to split them.
    private fun distinctFilters(n: Int) = (1..n).map { Filter(kinds = listOf(it), authors = listOf(it.toString().padStart(64, '0'))) }

    private suspend fun PoolRequests.receive(
        client: RecordingRelayClient,
        msg: Message,
    ): List<ReqCmd> {
        val before = client.sent.size
        onIncomingMessage(client, msg)
        return client.sent.drop(before).filterIsInstance<ReqCmd>()
    }

    private fun sync(
        pool: PoolRequests,
        url: NormalizedRelayUrl,
    ): List<ReqCmd> {
        pool.onConnecting(url)
        val sent = mutableListOf<Command>()
        pool.syncState(url) { sent.add(it) }
        return sent.filterIsInstance<ReqCmd>()
    }

    private val buzzNotice = NoticeMessage("invalid message: Invalid message format: REQ contains 13 filters, maximum is 10")

    @Test
    fun aBuzzNoticeSendsTheOverflowAsASiblingReq() =
        runTest {
            val pool = PoolRequests()
            val wanted = distinctFilters(13)
            pool.addOrUpdate("big", mapOf(buzz to wanted), null)
            sync(pool, buzz)

            val resent = pool.receive(RecordingRelayClient(buzz), buzzNotice)

            assertEquals(2, resent.size, "$resent")
            assertEquals("big", resent.first().subId)
            assertTrue(resent.all { it.filters.size <= 10 })
            assertEquals(2, resent.map { it.subId }.toSet().size, "each REQ has its own sub id")
            assertEquals(wanted.toSet(), resent.flatMap { it.filters }.toSet(), "nothing is dropped")
        }

    @Test
    fun aStatedCapByClosedSendsTheOverflowAsASiblingReq() =
        runTest {
            val pool = PoolRequests()
            val wanted = distinctFilters(5)
            pool.addOrUpdate("mixed", mapOf(buzz to wanted), null)
            sync(pool, buzz)

            val resent = pool.receive(RecordingRelayClient(buzz), ClosedMessage("mixed", "invalid: too many filters (max 3)"))

            assertEquals(listOf(3, 2), resent.map { it.filters.size })
            assertEquals(wanted.toSet(), resent.flatMap { it.filters }.toSet())
        }

    @Test
    fun theSiblingsAnswerAsOneSubscription() =
        runTest {
            val pool = PoolRequests()
            val listener = CountingListener()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
            sync(pool, buzz)
            val client = RecordingRelayClient(buzz)
            val reqs = pool.receive(client, buzzNotice)
            val sibling = reqs.last().subId

            pool.receive(client, EventMessage(sibling, Event("e", "p", 0, 13, emptyArray(), "", "s")))
            assertEquals(1, listener.events.size, "a sibling's event reaches the subscription's listener")

            pool.receive(client, EoseMessage("big"))
            assertEquals(0, listener.eoses.size, "one part is still loading")
            pool.receive(client, EoseMessage(sibling))
            assertEquals(1, listener.eoses.size)
            assertEquals(13, listener.eoses.single()!!.size, "the EOSE covers every part's filters")
        }

    @Test
    fun unsubscribingClosesEverySibling() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            sync(pool, buzz)
            val reqs = pool.receive(RecordingRelayClient(buzz), buzzNotice)

            pool.remove("big")
            val sent = mutableListOf<Command>()
            pool.sendToRelayIfChanged("big", setOf(buzz)) { _, cmd -> sent.add(cmd) }

            assertEquals(reqs.map { it.subId }.toSet(), sent.filterIsInstance<CloseCmd>().map { it.subId }.toSet())
            assertEquals(0, pool.activeSubscriptionCount())
        }

    @Test
    fun aReconnectSendsEverySibling() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            sync(pool, buzz)
            pool.receive(RecordingRelayClient(buzz), buzzNotice)

            val again = sync(pool, buzz)
            assertEquals(listOf(10, 3), again.map { it.filters.size })
        }

    @Test
    fun aSmallerSubscriptionClosesTheSiblingItNoLongerNeeds() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            sync(pool, buzz)
            val client = RecordingRelayClient(buzz)
            val reqs = pool.receive(client, buzzNotice)
            reqs.forEach { pool.receive(client, EoseMessage(it.subId)) }

            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(4)), null)
            val sent = mutableListOf<Command>()
            pool.sendToRelayIfChanged("big", setOf(buzz)) { _, cmd -> sent.add(cmd) }

            assertEquals(listOf(reqs.last().subId), sent.filterIsInstance<CloseCmd>().map { it.subId })
            assertEquals(listOf(4), sent.filterIsInstance<ReqCmd>().map { it.filters.size })
        }

    @Test
    fun aLimitsMessageSplitsUpFront() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            pool.receive(RecordingRelayClient(buzz), LimitsMessage(maxFilters = 10))

            assertEquals(listOf(10, 3), sync(pool, buzz).map { it.filters.size })
        }

    @Test
    fun aStatedRelayInformationCapSplitsUpFront() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)

            assertEquals(listOf(10, 3), sync(pool, buzz).map { it.filters.size })
        }

    @Test
    fun aFewSubscriptionsAllowedLimitHowManySiblingsGoOut() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("huge", mapOf(buzz to distinctFilters(50)), null)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = 8)

            val reqs = sync(pool, buzz)
            assertEquals(2, reqs.size, "a quarter of the relay's 8 subscriptions")
            assertTrue(reqs.all { it.filters.size == 10 })
        }

    @Test
    fun aCapStatedLaterResplitsALiveSubscription() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            sync(pool, buzz)
            pool.receive(RecordingRelayClient(buzz), EoseMessage("big"))

            val sent = mutableListOf<Command>()
            pool.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null) { sent.add(it) }

            assertEquals(listOf(10, 3), sent.filterIsInstance<ReqCmd>().map { it.filters.size })
        }

    private val timedOut = "error: query timed out"

    @Test
    fun aSplitWhoseLastPartEndsInClosedStillReportsItsEose() =
        runTest {
            val pool = PoolRequests()
            val listener = CountingListener()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
            sync(pool, buzz)
            val client = RecordingRelayClient(buzz)
            val sibling = pool.receive(client, buzzNotice).last().subId

            pool.receive(client, EoseMessage("big"))
            assertEquals(0, listener.eoses.size, "one part is still loading")
            pool.receive(client, ClosedMessage(sibling, timedOut))

            assertEquals(1, listener.eoses.size, "every part has ended: the EOSE is reported")
            assertEquals(10, listener.eoses.single()!!.size, "with the filters of the part that loaded")
            assertEquals(0, listener.closes.size, "one part loaded: the relay did not close the subscription")
        }

    @Test
    fun aPartsClosedIsHeldWhileAnotherPartLoads() =
        runTest {
            val pool = PoolRequests()
            val listener = CountingListener()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
            sync(pool, buzz)
            val client = RecordingRelayClient(buzz)
            val sibling = pool.receive(client, buzzNotice).last().subId

            pool.receive(client, ClosedMessage(sibling, timedOut))
            assertEquals(0, listener.closes.size, "the other part is still loading")
            assertEquals(0, listener.eoses.size)

            pool.receive(client, EoseMessage("big"))
            assertEquals(1, listener.eoses.size)
            assertEquals(0, listener.closes.size)
        }

    @Test
    fun everyPartClosedReportsOneClosed() =
        runTest {
            val pool = PoolRequests()
            val listener = CountingListener()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), listener)
            sync(pool, buzz)
            val client = RecordingRelayClient(buzz)
            val sibling = pool.receive(client, buzzNotice).last().subId

            pool.receive(client, ClosedMessage("big", timedOut))
            assertEquals(0, listener.closes.size, "the other part is still loading")
            pool.receive(client, ClosedMessage(sibling, timedOut))
            assertEquals(listOf(timedOut), listener.closes, "every part was closed")
            assertEquals(0, listener.eoses.size)
        }

    @Test
    fun fewerSubscriptionsAllowedLaterClosesTheSiblingsPastThem() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("huge", mapOf(buzz to distinctFilters(50)), null)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
            val reqs = sync(pool, buzz)
            assertEquals(4, reqs.size)
            val client = RecordingRelayClient(buzz)
            reqs.forEach { pool.receive(client, EoseMessage(it.subId)) }

            val sent = mutableListOf<Command>()
            pool.onRelayLimits(buzz, maxFilters = null, maxSubscriptions = 8) { sent.add(it) }

            assertEquals(reqs.drop(2).map { it.subId }.toSet(), sent.filterIsInstance<CloseCmd>().map { it.subId }.toSet(), "a quarter of 8: two REQs")
            assertEquals(0, sent.filterIsInstance<ReqCmd>().size, "the two kept are as they were")
        }

    @Test
    fun aReconnectReusesTheSplitItAlreadyWorkedOut() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13)), null)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
            val first = sync(pool, buzz)
            val again = sync(pool, buzz)

            assertEquals(2, again.size)
            first.zip(again).forEach { (a, b) -> assertSame(a.filters, b.filters, "${a.subId} was split once") }
        }

    @Test
    fun aRelayWithoutASplitKeepsTheReqsOwnFiltersOnItsEose() =
        runTest {
            val other = NormalizedRelayUrl("wss://nos.lol/")
            val pool = PoolRequests()
            val listener = CountingListener()
            pool.addOrUpdate("big", mapOf(buzz to distinctFilters(13), other to distinctFilters(13)), listener)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
            assertEquals(2, sync(pool, buzz).size)
            val toOther = sync(pool, other).single()

            pool.receive(RecordingRelayClient(other), EoseMessage("big"))
            assertSame(toOther.filters, listener.eoses.single(), "the EOSE of a REQ that was not split carries that REQ's filters")
        }

    @Test
    fun aFilterAddedInFrontChangesOnlyOnePart() =
        runTest {
            val pool = PoolRequests()
            val wanted = distinctFilters(25)
            pool.addOrUpdate("big", mapOf(buzz to wanted), null)
            pool.relayRefusals.onRelayLimits(buzz, maxFilters = 10, maxSubscriptions = null)
            val reqs = sync(pool, buzz)
            assertEquals(listOf(10, 10, 5), reqs.map { it.filters.size })
            val client = RecordingRelayClient(buzz)
            reqs.forEach { pool.receive(client, EoseMessage(it.subId)) }

            val added = Filter(kinds = listOf(99), authors = listOf("9".repeat(64)))
            pool.addOrUpdate("big", mapOf(buzz to listOf(added) + wanted), null)
            val sent = mutableListOf<Command>()
            pool.sendToRelayIfChanged("big", setOf(buzz)) { _, cmd -> sent.add(cmd) }

            val resent = sent.filterIsInstance<ReqCmd>()
            assertEquals(1, resent.size, "only the part the new filter went to is sent again: $resent")
            assertEquals(6, resent.single().filters.size)
            assertEquals(0, sent.filterIsInstance<CloseCmd>().size)
        }
}
