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
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * relay.us.whitenoise.chat (strfry + policy) CLOSES any REQ with 4 or more filters
 * (`ERROR: bad req: filter validation failed: invalid number of filters: N`) and
 * advertises no max_filters in NIP-11. Marmot subscribes to group messages with one
 * `{kinds:[445], #h:[group]}` filter per group in one REQ, so an account with 4+
 * groups on that relay loaded no group messages at all.
 */
class PoolRequestsFilterCapTest {
    private val relay = NormalizedRelayUrl("wss://relay.us.whitenoise.chat/")
    private val other = NormalizedRelayUrl("wss://nos.lol/")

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

    // The REQs under the subscriptions' own ids, without the sibling REQs carrying their filters past the cap.
    private fun List<ReqCmd>.primaries() = filter { '~' !in it.subId }

    private fun groupFilters(n: Int) = (1..n).map { Filter(kinds = listOf(445), tags = mapOf("h" to listOf("g$it")), since = 1000L + it) }

    // No two of these can be merged (kinds AND authors differ), so a cap has to trim them.
    private fun distinctFilters(n: Int) = (1..n).map { Filter(kinds = listOf(it), authors = listOf(it.toString().padStart(64, '0'))) }

    /** The REQs [msg] made the pool send to [client]'s relay. */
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

    @Test
    fun learnsTheCapFromTheRefusal() {
        assertEquals(3, RelayReqRefusals.parseMaxFilters("ERROR: bad req: filter validation failed: invalid number of filters: 4"))
        assertEquals(null, RelayReqRefusals.parseMaxFilters("ERROR: bad req: filter validation failed: kind not allowed: 21059"))
        assertEquals(10, RelayReqRefusals.parseMaxFilters("invalid message: Invalid message format: REQ contains 12 filters, maximum is 10"))
    }

    /**
     * Buzz refuses an over-cap REQ with a NOTICE, which names no subscription — the sub would wait
     * for an EOSE forever. The cap it names must be learned and the over-cap sub sent again under it.
     */
    @Test
    fun aBuzzNoticeResendsTheOverCapSubUnderTheCap() =
        kotlinx.coroutines.test.runTest {
            val buzz = NormalizedRelayUrl("wss://ws.communities.buzz.xyz/")
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(buzz to groupFilters(12)), null)
            pool.addOrUpdate("small", mapOf(buzz to groupFilters(2)), null)
            pool.onConnecting(buzz)
            pool.syncState(buzz) { }

            val client = RecordingRelayClient(buzz)
            pool.onIncomingMessage(client, NoticeMessage("invalid message: Invalid message format: REQ contains 12 filters, maximum is 10"))

            val resent = client.sent.filterIsInstance<ReqCmd>()
            assertEquals(listOf("big"), resent.map { it.subId }, "only the sub that went over the cap is re-sent")
            assertTrue(resent.single().filters.size <= 10)
        }

    @Test
    fun anUnrelatedNoticeChangesNothing() =
        kotlinx.coroutines.test.runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(relay to groupFilters(12)), null)
            sync(pool, relay)

            val client = RecordingRelayClient(relay)
            pool.onIncomingMessage(client, NoticeMessage("rate limited, slow down"))

            assertTrue(client.sent.isEmpty())
        }

    @Test
    fun perGroupFiltersAreMergedUnderTheCapAndSentAgainAtOnce() =
        kotlinx.coroutines.test.runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("groups", mapOf(relay to groupFilters(5)), null)
            assertEquals(5, sync(pool, relay).single().filters.size)

            val client = RecordingRelayClient(relay)
            pool.onIncomingMessage(client, ClosedMessage("groups", "ERROR: bad req: filter validation failed: invalid number of filters: 5"))

            val retry =
                client.sent
                    .filterIsInstance<ReqCmd>()
                    .single()
                    .filters
            assertEquals(1, retry.size, "five filters that differ only in #h become one")
            assertEquals((1..5).map { "g$it" }.toSet(), retry.single().tags!!["h"]!!.toSet())
            assertEquals(listOf(445), retry.single().kinds)
            assertEquals(1001L, retry.single().since, "the earliest since, so no group loses history")
        }

    @Test
    fun filtersThatCannotMergeGoOutInSiblingReqsUnderTheCap() =
        kotlinx.coroutines.test.runTest {
            val pool = PoolRequests()
            // Kinds AND authors differ, so no two of these can be merged.
            val distinct = (1..5).map { Filter(kinds = listOf(it), authors = listOf("$it".repeat(64))) }
            pool.addOrUpdate("mixed", mapOf(relay to distinct), null)
            sync(pool, relay)
            pool.onIncomingMessage(RecordingRelayClient(relay), ClosedMessage("mixed", "ERROR: bad req: filter validation failed: invalid number of filters: 4"))

            val reqs = sync(pool, relay)
            assertEquals(listOf(3, 2), reqs.map { it.filters.size }, "two REQs the relay accepts, not one it refuses")
            assertEquals(distinct.toSet(), reqs.flatMap { it.filters }.toSet(), "nothing is dropped")
        }

    @Test
    fun filtersWithALimitAreNotMerged() =
        kotlinx.coroutines.test.runTest {
            val pool = PoolRequests()
            val limited = (1..5).map { Filter(kinds = listOf(1), authors = listOf("a$it"), limit = 20) }
            pool.addOrUpdate("limited", mapOf(relay to limited), null)
            sync(pool, relay)
            pool.onIncomingMessage(RecordingRelayClient(relay), ClosedMessage("limited", "ERROR: bad req: filter validation failed: invalid number of filters: 4"))

            val reqs = sync(pool, relay)
            assertEquals(listOf(3, 2), reqs.map { it.filters.size })
            assertTrue(reqs.flatMap { it.filters }.all { it.authors!!.size == 1 }, "merging would change what each limit means")
        }

    @Test
    fun theCapOnlyAppliesToTheRelayThatRefused() =
        kotlinx.coroutines.test.runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("groups", mapOf(relay to groupFilters(5), other to groupFilters(5)), null)
            sync(pool, relay)
            pool.onIncomingMessage(RecordingRelayClient(relay), ClosedMessage("groups", "ERROR: bad req: filter validation failed: invalid number of filters: 5"))

            assertEquals(5, sync(pool, other).single().filters.size)
        }

    @Test
    fun anAccountsOwnListsMergeByKind() {
        // Seen on device: the account's own lists (mute sets, bookmarks, pins, …) as
        // several filters on the same author that differ only in their kinds.
        val me = listOf("a".repeat(64))
        val lists =
            listOf(
                Filter(kinds = listOf(30000, 39089, 10000), authors = me),
                Filter(kinds = listOf(10003, 30001, 30003), authors = me),
                Filter(kinds = listOf(1984), authors = me),
            )
        val merged = RelayReqRefusals.mergeForCap(lists).single()
        assertEquals(setOf(30000, 39089, 10000, 10003, 30001, 30003, 1984), merged.kinds!!.toSet())
        assertEquals(me, merged.authors)
    }

    @Test
    fun twoDifferencesAtOnceAreNotMerged() {
        // Different kinds AND different authors: the union would ask for pairs no filter wanted.
        val a = Filter(kinds = listOf(1), authors = listOf("a".repeat(64)))
        val b = Filter(kinds = listOf(7), authors = listOf("b".repeat(64)))
        assertEquals(2, RelayReqRefusals.mergeForCap(listOf(a, b)).size)
    }

    // ---- Refusals as relays really word them ----

    private val strfry = NormalizedRelayUrl("wss://relay.nostrdvm.com/")

    @Test
    fun parsesTheCapsRelaysState() {
        assertEquals(20, RelayReqRefusals.parseMaxFilters("too many filters (max 20)")) // relay.snort.social
        assertEquals(10, RelayReqRefusals.parseMaxFilters("invalid: too many filters (18 > max 10)")) // pipe.imwald.eu
        assertEquals(
            5,
            RelayReqRefusals.parseMaxFilters(
                "Subscription rejected: Too many filters: Number of filters per susbscription must be less then or equal to 5",
            ),
        )
        assertEquals(
            10,
            RelayReqRefusals.parseMaxFilters(
                "Subscription rejected: Too many filters: Number of filters per susbscription must be less then or equal to 10",
            ),
        )
        assertEquals(10, RelayReqRefusals.parseMaxFilters("too many filters: must be less than or equal to 10"))
    }

    @Test
    fun aRefusalThatStatesNoCapParsesToNothing() {
        listOf(
            "ERROR: bad req: arr too big",
            "unsupported: too many filters",
            "too many filters",
            "error: too many filters",
            "ERROR: bad req: filter validation failed: kind not allowed: 21059",
            "rate limited, slow down",
            "blocked: limit too high: 5000 (max 500)",
            "too many concurrent REQs",
        ).forEach { assertNull(RelayReqRefusals.parseMaxFilters(it), it) }
    }

    /**
     * strfry refuses a REQ of more filters than its cap with a NOTICE that names neither the
     * subscription nor the cap. Nothing answers the REQ, so the sub stayed in flight on that relay
     * and nothing was sent there again, not even once its filters would have fit.
     */
    @Test
    fun anArrTooBigNoticeResendsTheRefusedSubUnderTwenty() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(26)), null)
            assertEquals(26, sync(pool, strfry).single().filters.size)

            val client = RecordingRelayClient(strfry)
            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(listOf("watch"), resent.primaries().map { it.subId })
            assertEquals(
                20,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
            assertEquals(20, pool.relayRefusals.maxFilters(strfry))

            // Accepted at 20: the next change goes out as usual.
            pool.receive(client, EoseMessage("watch"))
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16)), null)
            val changed = mutableListOf<Command>()
            pool.sendToRelayIfChanged("watch", setOf(strfry)) { _, cmd -> changed.add(cmd) }
            assertEquals(
                16,
                changed
                    .filterIsInstance<ReqCmd>()
                    .single()
                    .filters.size,
            )
        }

    @Test
    fun aSecondArrTooBigHalvesTheCap() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(26)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(
                10,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
            assertEquals(10, pool.relayRefusals.maxFilters(strfry))
        }

    /** Subs of 49 and 26 filters, both sent to strfry and neither answered yet. */
    private fun twoOversizedReqsInFlight(): PoolRequests {
        val pool = PoolRequests()
        pool.addOrUpdate("big", mapOf(strfry to distinctFilters(49)), null)
        pool.addOrUpdate("medium", mapOf(strfry to distinctFilters(26)), null)
        sync(pool, strfry)
        return pool
    }

    /**
     * Each oversized REQ draws its own NOTICE. The second one is for a REQ that the first one's
     * re-send already replaced, so it must not halve the cap again.
     */
    @Test
    fun twoNoticesForTwoReqsDoNotHalveTwice() =
        runTest {
            val pool = twoOversizedReqsInFlight()
            val client = RecordingRelayClient(strfry)

            val first = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(setOf("big", "medium"), first.primaries().map { it.subId }.toSet())
            assertTrue(first.all { it.filters.size <= 20 })

            assertTrue(pool.receive(client, NoticeMessage("ERROR: bad req: arr too big")).isEmpty())
            assertEquals(20, pool.relayRefusals.maxFilters(strfry))

            val third = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(10, pool.relayRefusals.maxFilters(strfry))
            assertEquals(setOf("big", "medium"), third.primaries().map { it.subId }.toSet())
            assertTrue(third.all { it.filters.size <= 10 })
        }

    /** Notices still due on a connection that dropped never come: the next one may lower the cap. */
    @Test
    fun aReconnectForgetsTheNoticesStillDue() =
        runTest {
            val pool = twoOversizedReqsInFlight()
            val client = RecordingRelayClient(strfry)
            pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            pool.onDisconnected(strfry)
            assertTrue(sync(pool, strfry).primaries().all { it.filters.size == 20 })

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(10, pool.relayRefusals.maxFilters(strfry))
            assertEquals(setOf("big", "medium"), resent.primaries().map { it.subId }.toSet())
        }

    /**
     * A sub the relay answered was not refused: a cap guessed from another REQ must not trim it. It
     * cannot go under it either: the relay served 30, so the 49 it refused brings the cap to 30.
     */
    @Test
    fun aGuessedCapLeavesASubTheRelayAnsweredAlone() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("live", mapOf(strfry to distinctFilters(30)), null)
            pool.addOrUpdate("big", mapOf(strfry to distinctFilters(49)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("live"))

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(listOf("big"), resent.primaries().map { it.subId })
            assertEquals(
                30,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
            assertEquals(30, pool.relayRefusals.maxFilters(strfry))
        }

    private fun event(subId: String) = EventMessage(subId, Event("e", "p", 0, 1, emptyArray(), "", "s"))

    /**
     * "watch" is LIVE at 16 filters on [url], its filters grow to 26 and that REQ goes out, and an
     * event of the old live stream arrives before the relay's answer to it: strfry refuses an
     * oversized REQ before it replaces the subscription, so the old one keeps streaming.
     */
    private suspend fun grownWhileLive(
        url: NormalizedRelayUrl,
        client: RecordingRelayClient,
    ): PoolRequests {
        val pool = PoolRequests()
        pool.addOrUpdate("watch", mapOf(url to distinctFilters(16)), null)
        sync(pool, url)
        pool.receive(client, EoseMessage("watch"))
        pool.addOrUpdate("watch", mapOf(url to distinctFilters(26)), null)
        val grown = mutableListOf<Command>()
        pool.sendToRelayIfChanged("watch", setOf(url)) { _, cmd -> grown.add(cmd) }
        assertEquals(
            26,
            grown
                .filterIsInstance<ReqCmd>()
                .single()
                .filters.size,
        )
        pool.receive(client, event("watch"))
        return pool
    }

    @Test
    fun anEventOfTheOldLiveStreamDoesNotHideARefusalByNotice() =
        runTest {
            val client = RecordingRelayClient(strfry)
            val pool = grownWhileLive(strfry, client)

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(20, pool.relayRefusals.maxFilters(strfry))
            assertEquals(listOf("watch"), resent.primaries().map { it.subId })
            assertEquals(
                20,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
        }

    @Test
    fun anEventOfTheOldLiveStreamDoesNotHideARefusalByClosed() =
        runTest {
            val client = RecordingRelayClient(strfry)
            val pool = grownWhileLive(strfry, client)

            val resent = pool.receive(client, ClosedMessage("watch", "bad req: arr too big"))
            assertEquals(20, pool.relayRefusals.maxFilters(strfry), "26 refused: more than 20, so 20")
            assertEquals(
                20,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
        }

    @Test
    fun aStatedCapByNoticeResendsAReqThatReplacedALiveSub() =
        runTest {
            val buzz = NormalizedRelayUrl("wss://ws.communities.buzz.xyz/")
            val client = RecordingRelayClient(buzz)
            val pool = grownWhileLive(buzz, client)

            val resent = pool.receive(client, NoticeMessage("invalid message: Invalid message format: REQ contains 26 filters, maximum is 20"))
            assertEquals(listOf("watch"), resent.primaries().map { it.subId })
            assertEquals(
                20,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
        }

    /** A sub that was never live and got an event has been answered: neither counted nor re-sent. */
    @Test
    fun aReqAnsweredWithAnEventIsNotTakenForTheRefusedOne() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("answered", mapOf(strfry to distinctFilters(60)), null)
            pool.addOrUpdate("refused", mapOf(strfry to distinctFilters(18)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, event("answered"))

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(9, pool.relayRefusals.maxFilters(strfry), "guessed from the 18, the only REQ without an answer")
            assertEquals(listOf("refused"), resent.primaries().map { it.subId })
        }

    @Test
    fun anArrTooBigNoticeWithNothingInFlightTeachesNothing() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(26)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("watch"))

            assertTrue(pool.receive(client, NoticeMessage("ERROR: bad req: arr too big")).isEmpty())
            assertNull(pool.relayRefusals.maxFilters(strfry))
        }

    /** A CLOSED names the sub, so the count it refused is that sub's REQ: half of it is tried at once. */
    @Test
    fun aClosedThatStatesNoCapHalvesTheRefusedReq() =
        runTest {
            listOf(
                "unsupported: too many filters", // nostrcheck.me, relay.plebchain.club
                "too many filters", // relay.conduit.market
                "error: too many filters", // relay.44billion.net
                "bad req: arr too big", // strfry 1.1.0 and later
            ).forEach { reason ->
                val pool = PoolRequests()
                pool.addOrUpdate("big", mapOf(relay to distinctFilters(18)), null)
                pool.addOrUpdate("small", mapOf(relay to distinctFilters(4)), null)
                sync(pool, relay)
                val client = RecordingRelayClient(relay)

                val resent = pool.receive(client, ClosedMessage("big", reason))
                assertEquals(9, pool.relayRefusals.maxFilters(relay), reason)
                assertEquals(listOf("big"), resent.primaries().map { it.subId }, reason)
                assertEquals(
                    9,
                    resent
                        .primaries()
                        .single()
                        .filters.size,
                    reason,
                )

                // Refused again: the smaller REQ is not the shape refused before, so it goes at once.
                val again = pool.receive(client, ClosedMessage("big", reason))
                assertEquals(
                    4,
                    again
                        .primaries()
                        .single()
                        .filters.size,
                    reason,
                )
            }
        }

    @Test
    fun aStatedCapByNoticeResendsUnderIt() =
        runTest {
            val snort = NormalizedRelayUrl("wss://relay.snort.social/")
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(snort to distinctFilters(26)), null)
            sync(pool, snort)

            val resent = pool.receive(RecordingRelayClient(snort), NoticeMessage("too many filters (max 20)"))
            assertEquals(
                20,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
        }

    @Test
    fun aStatedCapByClosedResendsUnderIt() =
        runTest {
            val imwald = NormalizedRelayUrl("wss://pipe.imwald.eu/")
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(imwald to distinctFilters(18)), null)
            sync(pool, imwald)

            val resent = pool.receive(RecordingRelayClient(imwald), ClosedMessage("watch", "invalid: too many filters (18 > max 10)"))
            assertEquals(
                10,
                resent
                    .primaries()
                    .single()
                    .filters.size,
            )
        }

    @Test
    fun aGuessedCapOnlyAppliesToTheRelayThatRefused() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(relay to distinctFilters(18), other to distinctFilters(18)), null)
            sync(pool, relay)
            pool.onIncomingMessage(RecordingRelayClient(relay), ClosedMessage("big", "too many filters"))

            assertNull(pool.relayRefusals.maxFilters(other))
            assertEquals(18, sync(pool, other).single().filters.size)
        }

    @Test
    fun aLaterMessageNeverRaisesTheCap() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("big", mapOf(relay to distinctFilters(18)), null)
            sync(pool, relay)
            val client = RecordingRelayClient(relay)
            pool.receive(client, ClosedMessage("big", "too many filters"))
            assertEquals(9, pool.relayRefusals.maxFilters(relay))

            pool.receive(client, NoticeMessage("too many filters (max 20)"))
            pool.receive(client, ClosedMessage("big", "invalid: too many filters (18 > max 10)"))
            assertEquals(9, pool.relayRefusals.maxFilters(relay))
        }

    @Test
    fun aRefusedSingleFilterTeachesNothing() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("one", mapOf(relay to distinctFilters(1)), null)
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(1)), null)
            sync(pool, relay)
            sync(pool, strfry)

            pool.onIncomingMessage(RecordingRelayClient(relay), ClosedMessage("one", "too many filters"))
            pool.onIncomingMessage(RecordingRelayClient(strfry), NoticeMessage("ERROR: bad req: arr too big"))

            assertNull(pool.relayRefusals.maxFilters(relay))
            assertNull(pool.relayRefusals.maxFilters(strfry))
        }

    // A NOTICE names no REQ. It is pinned on the REQs written to the relay and not answered yet,
    // including one the sub has since replaced, never on whatever happens to be in flight when it
    // lands: relay.nostrdvm.com (strfry, 20 filters) was given a cap of 8 that way.

    /** Writes a REQ of [first] filters for [subId] on [url], closes the sub as an empty screen does, then writes one of [then]. */
    private fun PoolRequests.writeThenCloseThenWrite(
        subId: String,
        url: NormalizedRelayUrl,
        first: Int,
        then: Int,
    ) {
        addOrUpdate(subId, mapOf(url to distinctFilters(first)), null)
        sync(this, url)
        // The reply watcher has nothing on screen for a moment: its filters go to null, the sub is
        // removed and the pool sends CLOSE, while the relay has not answered the REQ yet.
        remove(subId)
        sendToRelayIfChanged(subId, setOf(url)) { relay, cmd -> onSent(relay, cmd) }
        // The next pass subscribes again, and the REQ goes out at once: nothing is in flight for it.
        addOrUpdate(subId, mapOf(url to distinctFilters(then)), null)
        val reopened = mutableListOf<Command>()
        sendToRelayIfChanged(subId, setOf(url)) { _, cmd -> reopened.add(cmd) }
        assertEquals(listOf(then), reopened.filterIsInstance<ReqCmd>().map { it.filters.size })
    }

    @Test
    fun aNoticeForAReqClosedAndReplacedIsPinnedOnTheReqItRefused() =
        runTest {
            val pool = PoolRequests()
            pool.writeThenCloseThenWrite("watch", strfry, first = 26, then = 16)

            val resent = pool.receive(RecordingRelayClient(strfry), NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(20, pool.relayRefusals.maxFilters(strfry), "the 26 was refused, not the 16 written after it")
            assertTrue(resent.isEmpty(), "the 16 is under the cap and its answer is still to come")
        }

    @Test
    fun aNoticeForAReqOfARelayThatLeftAndCameBackIsPinnedOnTheReqItRefused() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(26), other to distinctFilters(2)), null)
            sync(pool, strfry)
            // The relay drops out of the sub's relays, then comes back with fewer filters.
            pool.addOrUpdate("watch", mapOf(other to distinctFilters(2)), null)
            pool.sendToRelayIfChanged("watch", setOf(strfry)) { relay, cmd -> pool.onSent(relay, cmd) }
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16), other to distinctFilters(2)), null)
            val reopened = mutableListOf<Command>()
            pool.sendToRelayIfChanged("watch", setOf(strfry)) { _, cmd -> reopened.add(cmd) }
            assertEquals(listOf(16), reopened.filterIsInstance<ReqCmd>().map { it.filters.size })

            val resent = pool.receive(RecordingRelayClient(strfry), NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(20, pool.relayRefusals.maxFilters(strfry))
            assertTrue(resent.isEmpty())
        }

    @Test
    fun aClosedForAReqClosedAndReplacedIsPinnedOnTheReqItRefused() =
        runTest {
            val pool = PoolRequests()
            pool.writeThenCloseThenWrite("watch", strfry, first = 26, then = 16)

            // strfry from 1.1.0 names the sub. Relays answer a sub's REQs in order: this is the 26's.
            pool.receive(RecordingRelayClient(strfry), ClosedMessage("watch", "bad req: arr too big"))

            assertEquals(20, pool.relayRefusals.maxFilters(strfry), "the CLOSED answers the oldest REQ still owed an answer")
        }

    @Test
    fun aHeldReqIsNotTakenForTheRefusedOne() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16)), null)
            // A relay's back-off gate holds the REQ instead of writing it: the relay cannot refuse it.
            pool.onHeld(strfry, sync(pool, strfry).single())

            pool.receive(RecordingRelayClient(strfry), NoticeMessage("ERROR: bad req: arr too big"))

            assertNull(pool.relayRefusals.maxFilters(strfry))
        }

    @Test
    fun aRefusalOfNoMoreThanTheRelayServedTeachesNothing() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("served", mapOf(strfry to distinctFilters(18)), null)
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("served"))

            // Whatever it refused (a COUNT, a frame the pool does not hold), it was not the 16:
            // the relay has served 18.
            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            assertNull(pool.relayRefusals.maxFilters(strfry))
            assertTrue(resent.isEmpty())
        }

    @Test
    fun aGuessNeverGoesUnderWhatTheRelayServed() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("served", mapOf(strfry to distinctFilters(18)), null)
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(19)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("served"))

            val resent = pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(18, pool.relayRefusals.maxFilters(strfry), "half of 19 is 9, but the relay served 18")
            assertEquals(listOf(18), resent.primaries().map { it.filters.size })
        }

    @Test
    fun anEoseAfterACloseAndReplaceVouchesOnlyForTheSmallerReq() =
        runTest {
            val pool = PoolRequests()
            // The 26 was closed before the relay answered it; its EOSE may never come. The next EOSE
            // for the sub may be the 16's, so it shows the relay takes 16, not 26.
            pool.writeThenCloseThenWrite("watch", strfry, first = 26, then = 16)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("watch"))
            pool.addOrUpdate("other", mapOf(strfry to distinctFilters(18)), null)
            pool.sendToRelayIfChanged("other", setOf(strfry)) { _, _ -> }

            pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(16, pool.relayRefusals.maxFilters(strfry), "half of 18 is 9, raised to the 16 the relay served")
        }

    @Test
    fun anEoseThatAsksForAuthVouchesForNoCap() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("served", mapOf(strfry to distinctFilters(18)), null)
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16)), null)
            sync(pool, strfry)
            val client = RecordingRelayClient(strfry)
            pool.receive(client, EoseMessage("served", listOf(EoseMessage.HINT_AUTH)))

            pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(8, pool.relayRefusals.maxFilters(strfry), "the 18 may have been held back for AUTH, not served")
        }

    @Test
    fun aLateEoseForASubThatIsGoneStillAnswersItsReq() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("gone", mapOf(strfry to distinctFilters(26)), null)
            pool.addOrUpdate("watch", mapOf(strfry to distinctFilters(16)), null)
            sync(pool, strfry)
            pool.remove("gone")
            pool.sendToRelayIfChanged("gone", setOf(strfry)) { relay, cmd -> pool.onSent(relay, cmd) }
            val client = RecordingRelayClient(strfry)
            // The relay served the 26 before it saw the CLOSE.
            pool.receive(client, EoseMessage("gone"))

            pool.receive(client, NoticeMessage("ERROR: bad req: arr too big"))

            assertEquals(8, pool.relayRefusals.maxFilters(strfry), "the 26 was answered, so the notice refused the 16")
        }

    @Test
    fun eachRelayHasItsOwnLedger() =
        runTest {
            val pool = PoolRequests()
            pool.addOrUpdate("a", mapOf(strfry to distinctFilters(16)), null)
            pool.addOrUpdate("b", mapOf(other to distinctFilters(18)), null)
            sync(pool, strfry)
            sync(pool, other)

            pool.receive(RecordingRelayClient(strfry), NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(8, pool.relayRefusals.maxFilters(strfry), "half of this relay's 16, not of the other relay's 18")
            assertNull(pool.relayRefusals.maxFilters(other))

            pool.receive(RecordingRelayClient(other), NoticeMessage("ERROR: bad req: arr too big"))
            assertEquals(9, pool.relayRefusals.maxFilters(other), "its 18 is still on its own ledger")
        }
}
