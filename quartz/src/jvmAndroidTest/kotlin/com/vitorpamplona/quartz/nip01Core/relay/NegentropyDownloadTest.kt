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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DownloadPace
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncException
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchByIds
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchByIdsAnswered
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySyncFanOut
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.LimitsPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.RelayLimits
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip77Negentropy.NegOpenCmd
import com.vitorpamplona.quartz.testing.InProcessRelays
import com.vitorpamplona.quartz.testing.SyntheticEvents
import com.vitorpamplona.quartz.testing.preload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NIP-77 syncs against relays seen losing events in production without an error: the
 * reconcile named every id and the `REQ`s for them came back short, or the reconcile itself
 * covered only part of the set.
 */
class NegentropyDownloadTest {
    private val author = "ab".repeat(32)

    /** relay.nostr.net served 100 of a 500-id `REQ`, then `EOSE`: 1,100 of 5,219 downloaded. */
    @Test
    fun aRelayThatCapsTheIdsReqIsAskedForTheRest() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1))) { LimitsPolicy(RelayLimits(defaultLimit = 5, maxLimit = 10)) }

            assertEquals(30, result.needCount)
            assertEquals(30, result.downloaded, "every id the reconcile named is downloaded, ten at a time")
        }

    /** relay.conduit.market closes an ids-only filter: "wildcard subscriptions are not available". */
    @Test
    fun aRelayThatRefusesBareIdsGetsTheSyncKinds() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1))) { RefusesBareIds() }

            assertEquals(30, result.downloaded)
        }

    @Test
    fun aScopeWithoutKindsAddsItsAuthorsAfterARefusal() =
        runBlocking {
            val result = sync(30, Filter(authors = listOf(author))) { RefusesBareIds() }

            assertEquals(30, result.downloaded)
        }

    /** relay.ohstr.com reconciled its newest 500 of 25,691 events and finished clean. */
    @Test
    fun aRelayThatReconcilesOnlyItsNewestEventsIsAskedForTheOlderOnes() =
        runBlocking {
            val delivered = mutableListOf<String>()
            val result = sync(30, Filter(kinds = listOf(1)), onEvent = { delivered.add(it) }) { ReconcilesNewest(5) }

            assertEquals(30, result.downloaded)
            assertEquals(30, delivered.toSet().size)
        }

    /** The cut can fall inside a second: three events a second, five per reconcile. */
    @Test
    fun aCutInsideASecondDeliversEachEventOnce() =
        runBlocking {
            val events = List(30) { i -> SyntheticEvents.fakeEvent(idSeed = i + 1, pubKey = author, createdAt = 100L + i / 3) }
            val delivered = mutableListOf<String>()
            val result = sync(events, Filter(kinds = listOf(1)), onEvent = { delivered.add(it) }) { ReconcilesNewest(5) }

            assertEquals(30, delivered.size, "no event delivered twice: $delivered")
            assertEquals(30, delivered.toSet().size)
            assertEquals(30, result.downloaded)
        }

    /** Walks back pass by pass to the events we hold, and stops there. */
    @Test
    fun theWalkBackStopsAtTheEventsWeHold() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val held = events.take(20).map { IdAndTime(it.createdAt, it.id) }
            val delivered = mutableListOf<String>()
            val result = sync(events, Filter(kinds = listOf(1)), local = held, onEvent = { delivered.add(it) }) { ReconcilesNewest(5) }

            assertEquals(10, result.downloaded)
            assertEquals(events.drop(20).map { it.id }.toSet(), delivered.toSet())
        }

    /**
     * An incremental sync that already holds a truncating relay's newest events downloads
     * nothing in the first pass, and still has to look below them.
     */
    @Test
    fun holdingTheRelaysNewestEventsStillWalksBackPastThem() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val held = events.takeLast(20).map { IdAndTime(it.createdAt, it.id) }
            val delivered = mutableListOf<String>()
            val result = sync(events, Filter(kinds = listOf(1)), local = held, onEvent = { delivered.add(it) }) { ReconcilesNewest(5) }

            assertEquals(10, result.downloaded)
            assertEquals(events.take(10).map { it.id }.toSet(), delivered.toSet())
        }

    /**
     * The first pass against a truncating relay reports every older event of ours as a have:
     * it never looked there. Only what the walk-back confirms the relay lacks is handed back.
     */
    @Test
    fun onlyHavesTheRelayReallyLacksAreHandedBack() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val ours = SyntheticEvents.fakeEvent(idSeed = 999, pubKey = author, createdAt = 5)
            val held = events.take(10).map { IdAndTime(it.createdAt, it.id) } + IdAndTime(ours.createdAt, ours.id)
            val haves = mutableListOf<String>()

            val hub = InProcessRelays(defaultPolicy = { ReconcilesNewest(5) })
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val client = NostrClient(hub, scope)
            try {
                hub.getOrCreate(InProcessRelays.DEFAULT_URL).preload(events)
                val result =
                    withTimeout(20_000) {
                        client.negentropySync(
                            relay = InProcessRelays.DEFAULT_URL,
                            filter = Filter(kinds = listOf(1)),
                            localEntries = held,
                            idleTimeoutMs = 5_000,
                            onHaveIds = { haves.addAll(it) },
                        ) { }
                    }

                assertEquals(listOf(ours.id), haves)
                assertEquals(1, result.haveCount)
                assertEquals(20, result.downloaded)
            } finally {
                client.disconnect()
                scope.cancel()
                hub.close()
            }
        }

    /**
     * A relay that reconciled its whole set settles every have of ours in one pass: the look
     * below it finds nothing, so nothing is reconciled a second time.
     */
    @Test
    fun aRelayThatReconcilesEverythingIsReconciledOnce() =
        runBlocking {
            // Ours is older than anything the relay holds: below the reach of its one pass.
            val events = List(30) { i -> SyntheticEvents.fakeEvent(idSeed = i + 1, pubKey = author, createdAt = 100L + i) }
            val ours = SyntheticEvents.fakeEvent(idSeed = 999, pubKey = author, createdAt = 5)
            val opens = AtomicInteger()
            val haves = mutableListOf<String>()

            val result = syncWithHaves(events, listOf(IdAndTime(ours.createdAt, ours.id)), haves) { CountsOpens(opens) }

            assertEquals(listOf(ours.id), haves)
            assertEquals(30, result.downloaded)
            assertEquals(1, opens.get(), "one reconcile")
        }

    /**
     * Uploading to a relay that reconciles a sliver at a time, when it lacks nothing we would
     * download: only our haves keep the walk going, so the pass cap hands them back instead
     * of failing the sync.
     */
    @Test
    fun hitThePassCapWithOnlyHavesLeftHandsThemBack() =
        runBlocking {
            // More events than MAX_SYNC_PASSES (200), all held, reconciled two at a time.
            val events = SyntheticEvents.batch(450, kind = 1) { author }
            val haves = mutableListOf<String>()

            val result = syncWithHaves(events, events.map { IdAndTime(it.createdAt, it.id) }, haves) { ReconcilesNewest(2) }

            assertEquals(0, result.downloaded)
            assertEquals(haves.size, haves.toSet().size, "no have handed back twice")
            assertTrue(haves.isNotEmpty(), "the ones below the cap are handed back, best effort")
        }

    /** A relay that ignores the window's `until` names the same newest events every pass. */
    @Test
    fun aRelayThatIgnoresTheWindowEndsWithoutDeliveringTwice() =
        runBlocking {
            val delivered = mutableListOf<String>()
            sync(30, Filter(kinds = listOf(1)), onEvent = { delivered.add(it) }) { IgnoresUntil(5) }

            assertEquals(delivered.size, delivered.toSet().size, "no event delivered twice: $delivered")
        }

    /**
     * search.brainstorm.world reads only with a NIP-50 token (`include:spam`) and refuses a
     * `REQ` without it `auth-required:`. The reconcile carried the token, so every id it named
     * must be asked for with it too: without it the sync named 2 needs and downloaded none.
     */
    @Test
    fun theSearchTokenOfTheReconciledFilterGoesOutWithTheIds() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1), search = SEARCH_TOKEN)) { RequiresSearchToken() }

            assertEquals(30, result.needCount)
            assertEquals(30, result.downloaded, "every id is asked for with the token the relay demands")
        }

    /**
     * A search with words is applied differently to an ids `REQ` by some relays, or refused
     * there outright, so the ids go out without it, as before tokens were carried: a relay that
     * reconciles `hello` but rejects `search` on a `REQ` still serves every id.
     */
    @Test
    fun aSearchWithWordsIsLeftOffTheIdsReq() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1), search = "hello")) { RefusesSearchOnReq() }

            assertEquals(30, result.needCount)
            assertEquals(30, result.downloaded, "the ids are asked for without the search the relay refuses on a REQ")
        }

    /** A search with words on a token relay: refused without its token, the ids are asked again with it. */
    @Test
    fun aRefusedIdsReqIsAskedAgainWithTheSearch() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1), search = "hello $SEARCH_TOKEN")) { RequiresSearchToken(contains = true) }

            assertEquals(30, result.needCount)
            assertEquals(30, result.downloaded, "re-asked with the search after the auth-required refusal")
        }

    @Test
    fun eventsTheRelaySendsUnaskedAreNotCollected() =
        runBlocking {
            val events = SyntheticEvents.batch(10, kind = 1) { author }
            val client = DropsFirst(this, events.take(5), drops = 0, extra = events.drop(5))

            val got = client.fetchByIds(InProcessRelays.DEFAULT_URL, events.take(5).map { it.id }, idleTimeoutMs = 5_000)

            assertEquals(events.take(5).map { it.id }.toSet(), got.map { it.id }.toSet())
        }

    /** A relay that will not take a connection stops the sync's downloads instead of idling each batch. */
    @Test
    fun aPaceGivesUpAfterRoundsKeepFailing() =
        runBlocking {
            val events = SyntheticEvents.batch(5, kind = 1) { author }
            val client = DropsFirst(this, events, drops = Int.MAX_VALUE)
            val pace = DownloadPace(pause = {})

            client.fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = pace)
            client.fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = pace)

            assertTrue(pace.gaveUp)
            assertEquals(6, client.requests, "four rounds of the first batch, two of the second")
        }

    /** no.str.cr closes the socket under several 500-id downloads at once; every one in flight lost its ids. */
    @Test
    fun aBatchTheRelayDroppedIsAskedForAgainOneAtATime() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val client = DropsFirst(this, events, drops = 1)
            val pace = DownloadPace(pause = {})

            val got = client.fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = pace)

            assertEquals(30, got.size)
            assertEquals(2, client.requests)
            assertFalse(pace.overlapping, "the sync's other batches stop overlapping")
        }

    @Test
    fun aRelayThatKeepsDroppingIsGivenUpOn() =
        runBlocking {
            val events = SyntheticEvents.batch(5, kind = 1) { author }
            val client = DropsFirst(this, events, drops = Int.MAX_VALUE)

            val got = client.fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = DownloadPace(pause = {}))

            assertEquals(0, got.size)
            assertEquals(4, client.requests, "the first ask and three re-asks")
        }

    /**
     * Seen in vespa-relay's audits: a by-id `REQ` that went unanswered came back short, the sync
     * succeeded, and its window was recorded complete up to 500 events short.
     */
    @Test
    fun aBatchTheRelayNeverAnsweredIsAskedForAgain() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }

            assertEquals(30, syncIgnoring(events, ignored = 1).downloaded)
        }

    /** Asked twice and never answered: the sync says so instead of returning a set with a hole. */
    @Test
    fun aBatchTheRelayNeverAnswersFailsTheSync() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }

            val e = assertFailsWith<NegentropySyncException> { syncIgnoring(events, ignored = 2) }
            assertEquals(NegentropySyncException.Failure.DOWNLOADS_FAILED, e.failure)
        }

    /** As a relay does past its concurrent subscriptions: refused in the crowd, served alone. */
    @Test
    fun aBatchTheRelayClosedIsAskedForAgain() =
        runBlocking {
            val result = sync(30, Filter(kinds = listOf(1))) { ClosesIds(closed) }

            assertEquals(30, result.downloaded)
        }

    @Test
    fun aRelayThatClosesEveryIdsReqFailsTheSync() =
        runBlocking {
            closed.set(Int.MAX_VALUE)

            val e = assertFailsWith<NegentropySyncException> { sync(30, Filter(kinds = listOf(1))) { ClosesIds(closed) } }
            assertEquals(NegentropySyncException.Failure.DOWNLOADS_FAILED, e.failure)
        }

    /** Named, then deleted before the `REQ`: the relay answered, so nothing is owed. */
    @Test
    fun anIdTheRelayAnswersWithoutIsNotAFailure() =
        runBlocking {
            val gone = SyntheticEvents.batch(30, kind = 1) { author }[10].id
            val result = sync(30, Filter(kinds = listOf(1))) { LeavesOut(gone) }

            assertEquals(30, result.needCount)
            assertEquals(29, result.downloaded)
        }

    /** The re-asks of a refused batch wait for the downloads still running, or they are refused again. */
    @Test
    fun aRelayPastItsSubscriptionLimitServesEveryBatch() =
        runBlocking {
            assertEquals(40, overlapping(batches = 8, idleTimeoutMs = 5_000) { LimitsReqs(this, it, limit = 2, everyMs = 60) })
        }

    /** The same, by a relay that ignores what is past its limit. */
    @Test
    fun aRelayThatIgnoresReqsPastItsLimitServesEveryBatch() =
        runBlocking {
            assertEquals(20, overlapping(batches = 4, idleTimeoutMs = 400) { LimitsReqs(this, it, limit = 2, everyMs = 250, silent = true) })
        }

    /** How many events came of [batches] of five asked for at once under one pace. */
    private suspend fun overlapping(
        batches: Int,
        idleTimeoutMs: Long,
        relay: CoroutineScope.(List<Event>) -> LimitsReqs,
    ): Int =
        coroutineScope {
            val events = SyntheticEvents.batch(batches * 5, kind = 1) { author }
            val client = relay(events)
            val pace = DownloadPace(pause = {})
            events
                .chunked(5)
                .map { batch -> async { client.fetchByIds(InProcessRelays.DEFAULT_URL, batch.map { it.id }, idleTimeoutMs, pace = pace).size } }
                .awaitAll()
                .sum()
        }

    /** `EOSE` then `CLOSED` is an answer: the id it left out is not asked for over and over. */
    @Test
    fun aRelayThatClosesAfterItsEoseHasAnswered() =
        runBlocking {
            val events = SyntheticEvents.batch(5, kind = 1) { author }
            val client = DropsFirst(this, events.drop(1), drops = 0, closesAfterEose = true)

            val got = client.fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = DownloadPace(pause = {}))

            assertEquals(4, got.size)
            assertEquals(2, client.requests, "the batch, then the one id it left out")
        }

    @Test
    fun aFanOutAsksAgainForABatchTheRelayNeverAnswered() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }

            assertEquals(30, syncIgnoring(events, ignored = 1, fanOut = true).downloaded)
            val e = assertFailsWith<NegentropySyncException> { syncIgnoring(events, ignored = 2, fanOut = true) }
            assertEquals(NegentropySyncException.Failure.DOWNLOADS_FAILED, e.failure)
        }

    /** One batch the relay never answers does not cost the ones behind it: they arrive, then the sync fails. */
    @Test
    fun aSyncDownloadsPastABatchTheRelayNeverAnswers() =
        runBlocking {
            for (fanOut in listOf(false, true)) {
                val delivered = mutableListOf<String>()
                val e = assertFailsWith<NegentropySyncException> { sync(1_000, delivered, fanOut, workers = 1) { ClosesIdsWith(it) } }

                assertEquals(NegentropySyncException.Failure.DOWNLOADS_FAILED, e.failure)
                assertEquals(990, delivered.toSet().size, "every other batch was delivered (fanOut=$fanOut)")
                assertTrue("10 ids" in e.detail, e.detail)
            }
        }

    /** A relay that refuses every download is not asked for each of a hundred batches. */
    @Test
    fun aSyncStopsOnceBatchAfterBatchGoesUnanswered() =
        runBlocking<Unit> {
            closed.set(Int.MAX_VALUE)
            listOf(false, true)
                .map { fanOut ->
                    async {
                        val asked = AtomicInteger()
                        val e = assertFailsWith<NegentropySyncException> { sync(1_000, mutableListOf(), fanOut, workers = 1) { ClosesIds(closed, asked) } }

                        assertEquals(NegentropySyncException.Failure.DOWNLOADS_FAILED, e.failure)
                        assertEquals(12, asked.get(), "three batches, four times each (fanOut=$fanOut)")
                    }
                }.awaitAll()
        }

    /** A socket that dies under eight overlapping batches failed once, not eight times. */
    @Test
    fun aDropUnderManyOverlappingBatchesIsOneFailure() =
        runBlocking {
            val events = SyntheticEvents.batch(40, kind = 1) { author }
            val client = DropsFirst(this, events, drops = 8)
            val pace = DownloadPace(pause = {})

            val got =
                events
                    .chunked(5)
                    .map { batch -> async { client.fetchByIds(InProcessRelays.DEFAULT_URL, batch.map { it.id }, idleTimeoutMs = 5_000, pace = pace).size } }
                    .awaitAll()

            assertEquals(40, got.sum())
            assertFalse(pace.gaveUp)
        }

    /** The connection we signed in on dropped, and the relay asks again on the next one. */
    @Test
    fun aRelayThatAsksForAuthAgainAfterADropIsSignedInToAgain() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val client = GatesReads(this, events, dropsAfterAuth = 1) { listener, relay, filters -> listener.onClosed("auth-required: sign in", relay, filters) }

            assertEquals(30, client.fetch(events))
            assertEquals(2, client.signIns)
        }

    /** NIP-67: the relay answers what anyone may read, and says a signed-in reader gets more. */
    @Test
    fun anEoseAuthHintIsSignedInToAndAskedAgain() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val client =
                GatesReads(this, events) { listener, relay, filters ->
                    events.take(10).filter { e -> filters.any { it.match(e) } }.forEach { listener.onEvent(it, false, relay, filters) }
                    listener.onEose(relay, filters, listOf(EoseMessage.HINT_AUTH))
                }

            assertEquals(30, client.fetch(events))
            assertEquals(3, client.requests, "what anyone may read, nothing more, then the rest")
        }

    /** With nobody to sign in, ids held back behind the hint are not ids the relay lacks. */
    @Test
    fun anEoseAuthHintNobodyAnswersLeavesTheIdsUnanswered() =
        runBlocking {
            val events = SyntheticEvents.batch(30, kind = 1) { author }
            val client = GatesReads(this, events, signsIn = false) { listener, relay, filters -> listener.onEose(relay, filters, listOf(EoseMessage.HINT_AUTH)) }

            val answer = client.fetchByIdsAnswered(InProcessRelays.DEFAULT_URL, events.map { it.id }, 5_000, null, DownloadPace(pause = {}))

            assertEquals(30, answer.unanswered.size)
        }

    /** Relays that ask for a login without NIP-01's `auth-required:` word. */
    @Test
    fun aRefusalThatAsksForALoginInItsOwnWordsIsSignedInTo() =
        runBlocking {
            for (words in listOf("please authenticate first", "restricted: authentication required", "ERROR: you must log in to read")) {
                val events = SyntheticEvents.batch(30, kind = 1) { author }
                val client = GatesReads(this, events) { listener, relay, filters -> listener.onClosed(words, relay, filters) }

                assertEquals(30, client.fetch(events), words)
                assertEquals(1, client.signIns, words)
                assertEquals(2, client.requests, words)
            }
        }

    private suspend fun GatesReads.fetch(events: List<Event>) = fetchByIds(InProcessRelays.DEFAULT_URL, events.map { it.id }, idleTimeoutMs = 5_000, pace = DownloadPace(pause = {})).size

    /** The by-id `REQ`s [ClosesIds] still refuses. */
    private val closed = AtomicInteger(1)

    /** What a sync brought, by either entry point. */
    private class Brought(
        val downloaded: Int,
    )

    /** A sync over a socket that loses the first [ignored] by-id `REQ`s. */
    private suspend fun syncIgnoring(
        events: List<Event>,
        ignored: Int,
        fanOut: Boolean = false,
    ): Brought {
        val hub = InProcessRelays()
        val left = AtomicInteger(ignored)
        val wanted = events.map { it.id }
        val lossy =
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ): WebSocket {
                    val socket = hub.build(url, out)
                    return object : WebSocket by socket {
                        override fun send(msg: String): Boolean {
                            val byId = msg.startsWith("[\"REQ\"") && wanted.any { it in msg }
                            return if (byId && left.getAndDecrement() > 0) true else socket.send(msg)
                        }
                    }
                }
            }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val client = NostrClient(lossy, scope)
        val url = InProcessRelays.DEFAULT_URL
        val filter = Filter(kinds = listOf(1))
        try {
            hub.getOrCreate(url).preload(events)
            return withTimeout(20_000) {
                if (fanOut) {
                    Brought(negentropySyncFanOut(listOf(client), url, filter, idleTimeoutMs = 1_000) { }.downloaded)
                } else {
                    Brought(client.negentropySync(url, filter, idleTimeoutMs = 1_000) { }.downloaded)
                }
            }
        } finally {
            client.disconnect()
            scope.cancel()
            hub.close()
        }
    }

    private suspend fun sync(
        count: Int,
        filter: Filter,
        onEvent: (String) -> Unit = {},
        policy: () -> IRelayPolicy,
    ): NegentropySyncResult = sync(SyntheticEvents.batch(count, kind = 1) { author }, filter, onEvent = onEvent, policy = policy)

    private suspend fun sync(
        events: List<Event>,
        filter: Filter,
        local: List<IdAndTime> = emptyList(),
        onEvent: (String) -> Unit = {},
        policy: () -> IRelayPolicy,
    ): NegentropySyncResult {
        val hub = InProcessRelays(defaultPolicy = policy)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val client = NostrClient(hub, scope)
        try {
            hub.getOrCreate(InProcessRelays.DEFAULT_URL).preload(events)
            return withTimeout(20_000) {
                client.negentropySync(relay = InProcessRelays.DEFAULT_URL, filter = filter, localEntries = local, idleTimeoutMs = 5_000) { onEvent(it.id) }
            }
        } finally {
            client.disconnect()
            scope.cancel()
            hub.close()
        }
    }

    /** A sync of [count] events in batches of ten, collecting what it delivers, even when it throws. */
    private suspend fun sync(
        count: Int,
        delivered: MutableList<String>,
        fanOut: Boolean,
        workers: Int = 8,
        policy: (refused: String) -> IRelayPolicy,
    ) {
        val events = SyntheticEvents.batch(count, kind = 1) { author }
        val hub = InProcessRelays(defaultPolicy = { policy(events[count / 2].id) })
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val client = NostrClient(hub, scope)
        val url = InProcessRelays.DEFAULT_URL
        try {
            hub.getOrCreate(url).preload(events)
            withTimeout(60_000) {
                if (fanOut) {
                    negentropySyncFanOut(listOf(client), url, Filter(kinds = listOf(1)), reqsPerClient = workers, fetchBatch = 10, idleTimeoutMs = 5_000) { delivered.add(it.id) }
                } else {
                    client.negentropySync(url, Filter(kinds = listOf(1)), maxConcurrentReqs = workers, fetchBatch = 10, idleTimeoutMs = 5_000) { delivered.add(it.id) }
                }
            }
        } finally {
            client.disconnect()
            scope.cancel()
            hub.close()
        }
    }

    private suspend fun syncWithHaves(
        events: List<Event>,
        local: List<IdAndTime>,
        haves: MutableList<String>,
        policy: () -> IRelayPolicy,
    ): NegentropySyncResult {
        val hub = InProcessRelays(defaultPolicy = policy)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val client = NostrClient(hub, scope)
        try {
            hub.getOrCreate(InProcessRelays.DEFAULT_URL).preload(events)
            return withTimeout(60_000) {
                client.negentropySync(
                    relay = InProcessRelays.DEFAULT_URL,
                    filter = Filter(kinds = listOf(1)),
                    localEntries = local,
                    idleTimeoutMs = 5_000,
                    onHaveIds = { haves.addAll(it) },
                ) { }
            }
        } finally {
            client.disconnect()
            scope.cancel()
            hub.close()
        }
    }

    /** Serves everything, counting the reconciles it is asked for. */
    private class CountsOpens(
        private val opens: AtomicInteger,
    ) : PassThroughPolicy() {
        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> {
            opens.incrementAndGet()
            return PolicyResult.Accepted(cmd)
        }
    }

    /** Builds every reconcile from its newest [n] matches, as ohstr does with its `max_limit`. */
    private class ReconcilesNewest(
        private val n: Int,
    ) : PassThroughPolicy() {
        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> = PolicyResult.Accepted(NegOpenCmd(cmd.subId, cmd.filter.copy(limit = n), cmd.initialMessage))
    }

    /** Reconciles its newest [n] matches whatever window it is asked for. */
    private class IgnoresUntil(
        private val n: Int,
    ) : PassThroughPolicy() {
        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> = PolicyResult.Accepted(NegOpenCmd(cmd.subId, cmd.filter.copy(until = null, limit = n), cmd.initialMessage))
    }

    /**
     * Answers only reads that carry [SEARCH_TOKEN] (as the whole search, or one of its words
     * when [contains]), as search.brainstorm.world does, then serves them as plain filters: the
     * token is an access switch there, not a text query.
     */
    private class RequiresSearchToken(
        private val contains: Boolean = false,
    ) : PassThroughPolicy() {
        private fun hasToken(search: String?) = if (contains) search?.split(' ')?.contains(SEARCH_TOKEN) == true else search == SEARCH_TOKEN

        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> =
            if (hasToken(cmd.filter.search)) {
                PolicyResult.Accepted(NegOpenCmd(cmd.subId, cmd.filter.copy(search = null), cmd.initialMessage))
            } else {
                PolicyResult.Rejected(AUTH_REQUIRED)
            }

        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> =
            if (cmd.filters.all { hasToken(it.search) }) {
                PolicyResult.Accepted(ReqCmd(cmd.subId, cmd.filters.map { it.copy(search = null) }))
            } else {
                PolicyResult.Rejected(AUTH_REQUIRED)
            }
    }

    /** Reconciles a search (as plain recall, here) but refuses `search` on a `REQ`. */
    private class RefusesSearchOnReq : PassThroughPolicy() {
        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> = PolicyResult.Accepted(NegOpenCmd(cmd.subId, cmd.filter.copy(search = null), cmd.initialMessage))

        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { it.search != null }) PolicyResult.Rejected("unsupported: search") else PolicyResult.Accepted(cmd)
    }

    /** Closes the first [left] `REQ`s for events by id; quartz's one-id keep-alive is let through. */
    private class ClosesIds(
        private val left: AtomicInteger,
        private val asked: AtomicInteger = AtomicInteger(),
    ) : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> =
            if (cmd.filters.any { (it.ids?.size ?: 0) > 1 } && asked.incrementAndGet() > 0 && left.getAndDecrement() > 0) {
                PolicyResult.Rejected("rate-limited: too many concurrent REQs")
            } else {
                PolicyResult.Accepted(cmd)
            }
    }

    /** Closes every `REQ` that names [refused]. */
    private class ClosesIdsWith(
        private val refused: String,
    ) : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { refused in it.ids.orEmpty() }) PolicyResult.Rejected("error: could not load") else PolicyResult.Accepted(cmd)
    }

    /** Reconciles [gone] but serves every `REQ` without it. */
    private class LeavesOut(
        private val gone: String,
    ) : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = PolicyResult.Accepted(ReqCmd(cmd.subId, cmd.filters.map { f -> f.ids?.let { ids -> f.copy(ids = ids.map { if (it == gone) "0".repeat(64) else it }) } ?: f }))
    }

    /** Refuses a `REQ` filter that names ids and nothing else, as conduit does. */
    private class RefusesBareIds : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> =
            if (cmd.filters.any { it.ids != null && it.kinds == null && it.authors == null && it.tags == null }) {
                PolicyResult.Rejected("blocked: wildcard subscriptions are not available when private messages are enabled")
            } else {
                PolicyResult.Accepted(cmd)
            }
    }

    private companion object {
        const val SEARCH_TOKEN = "include:spam"
        const val AUTH_REQUIRED = "auth-required: this relay answers through a web of trust"
    }
}
