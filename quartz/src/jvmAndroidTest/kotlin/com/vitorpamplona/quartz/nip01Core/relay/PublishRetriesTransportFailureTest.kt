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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.testing.InProcessRelays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A relay that hangs up between our EVENT frame and its OK told us nothing:
 * the event may be stored, or it may not. We reported it as a failed publish
 * and never tried again, which is how the Marmot interop harness kept losing
 * a message a run to `disconnected before OK` on a loopback relay that was
 * perfectly healthy a second later.
 *
 * A Nostr event is idempotent under its own id, so re-sending it after a
 * transport failure costs a duplicate the relay collapses and buys the OK we
 * were owed. The retry stays inside the caller's existing timeout, so nothing
 * waits longer than it used to.
 */
class PublishRetriesTransportFailureTest {
    private val hub = InProcessRelays()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        hub.close()
    }

    /**
     * Wraps the in-process hub and hangs up the first [dropFirstConnections]
     * sockets the moment they carry an `EVENT` frame — the relay took our
     * bytes and vanished before answering, which is the case that has no
     * verdict in it.
     */
    private class HangsUpOnFirstEvent(
        private val delegate: WebsocketBuilder,
        private val dropFirstConnections: Int,
        /**
         * How long the relay takes to come back after it hung up. A real one
         * does not reappear instantly, and the reconnect is the part the retry
         * has to have time for.
         */
        private val reconnectDelayMs: Long = 0,
    ) : WebsocketBuilder {
        val eventFramesSeen = AtomicInteger(0)
        private val socketsBuilt = AtomicInteger(0)

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            val index = socketsBuilt.getAndIncrement()
            if (index >= dropFirstConnections && reconnectDelayMs > 0) Thread.sleep(reconnectDelayMs)
            val inner = delegate.build(url, out)
            val hangUp = index < dropFirstConnections
            return object : WebSocket by inner {
                override fun send(msg: String): Boolean {
                    if (!msg.startsWith("[\"EVENT\"")) return inner.send(msg)
                    eventFramesSeen.incrementAndGet()
                    if (!hangUp) return inner.send(msg)
                    // Take the bytes, answer nothing, drop the socket. disconnect()
                    // reports the close itself: a session ends with exactly one
                    // terminal callback (see WebSocket), so a second onClosed here
                    // would be a drop no real socket ever reports.
                    inner.disconnect()
                    return true
                }
            }
        }
    }

    /**
     * The retry used to clear the backoff of every relay in the pool and redial
     * them all, so one relay hanging up mid-publish woke every relay the pool had
     * parked, including the ones held off for minutes (unresolvable hosts).
     */
    @Test
    fun aRetryRedialsOnlyTheRelayThatHungUp() =
        runBlocking {
            val parked = RelayUrlNormalizer.normalizeOrNull("wss://gone.example.com/")!!
            val parkedDials = AtomicInteger(0)
            val hangsUp = HangsUpOnFirstEvent(hub, dropFirstConnections = 1)
            val builder =
                object : WebsocketBuilder {
                    override fun build(
                        url: NormalizedRelayUrl,
                        out: WebSocketListener,
                    ): WebSocket {
                        if (url != parked) return hangsUp.build(url, out)
                        return object : WebSocket {
                            override fun needsReconnect() = false

                            override fun connect() {
                                parkedDials.incrementAndGet()
                                // Name resolution failed: the pool parks the relay for minutes.
                                out.onFailure(UnknownHostException("gone.example.com"), null, null)
                            }

                            override fun disconnect() {}

                            override fun send(msg: String) = false
                        }
                    }
                }
            val client = NostrClient(builder, scope)
            client.keepConnected(parked)
            withTimeout(5_000) { while (parkedDials.get() == 0) delay(20) }
            delay(500)
            val dialsBefore = parkedDials.get()

            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("one relay hangs up"))
            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    timeoutInSeconds = 20,
                )
            assertTrue(results.values.single().accepted)
            assertTrue(hangsUp.eventFramesSeen.get() >= 2, "the hung-up relay is retried")
            delay(500)

            assertEquals(dialsBefore, parkedDials.get(), "the parked relay keeps its backoff")
            client.disconnect()
        }

    @Test
    fun aDisconnectBeforeTheOkIsRetriedAndSucceeds() =
        runBlocking {
            val builder = HangsUpOnFirstEvent(hub, dropFirstConnections = 1)
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("survives a hang-up"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    timeoutInSeconds = 20,
                )

            assertEquals(1, results.size)
            val result = results.values.single()
            assertTrue(
                result.accepted,
                "the retry must land the event: the relay was healthy, it just hung up before the OK " +
                    "(got \"${result.message}\")",
            )
            assertTrue(
                builder.eventFramesSeen.get() >= 2,
                "the event has to actually go out a second time, not just be re-reported",
            )
            client.disconnect()
        }

    @Test
    fun aRetryOutlivesTheCallersOriginalDeadline() =
        runBlocking {
            // The bug this pins: the retry was issued and then timed out before
            // the relay could answer, so the publish did the work and threw the
            // answer away. The hang-up costs the whole one-second budget here —
            // only the grace granted when the retry is issued can land it.
            val builder =
                HangsUpOnFirstEvent(
                    hub,
                    dropFirstConnections = 1,
                    reconnectDelayMs = 1_500,
                )
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("slow to come back"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    timeoutInSeconds = 1,
                )

            val result = results.values.single()
            assertTrue(
                result.accepted,
                "a retry issued at the edge of the budget must be given time to answer " +
                    "(got \"${result.message}\")",
            )
            client.disconnect()
        }

    @Test
    fun aRelayThatKeepsHangingUpStillReportsTheTransportFailure() =
        runBlocking {
            // Every socket dies the same way, so no retry can help. The result
            // must still name the transport failure rather than claim success
            // or hide the relay.
            val builder = HangsUpOnFirstEvent(hub, dropFirstConnections = Int.MAX_VALUE)
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("never lands"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    // Short on purpose: the verdict is the same whether the loop ends on the second
                    // hang-up or at the deadline (an unanswered retry is reported DISCONNECTED),
                    // and a deadline wait costs this plus TRANSPORT_RETRY_GRACE_MS.
                    timeoutInSeconds = 2,
                )

            val result = results.getValue(InProcessRelays.DEFAULT_URL)
            assertFalse(result.accepted)
            assertTrue(
                result.isTransportFailure,
                "a hang-up is never a verdict from the relay (got \"${result.message}\")",
            )
            client.disconnect()
        }

    @Test
    fun aHealthyPublishStillTakesOneRoundTrip() =
        runBlocking {
            val builder = HangsUpOnFirstEvent(hub, dropFirstConnections = 0)
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("no retry needed"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    timeoutInSeconds = 20,
                )

            assertTrue(results.values.single().accepted)
            assertEquals(
                1,
                builder.eventFramesSeen.get(),
                "an OK on the first try must not be followed by a speculative resend",
            )
            client.disconnect()
        }

    @Test
    fun aRetryOnOneRelayLeavesTheOthersConnected() =
        runBlocking {
            // The retry used to reconnect the whole pool: every healthy socket was torn down and
            // dialed again (resending every REQ, redoing every AUTH) because one relay hung up.
            val flaky = RelayUrlNormalizer.normalize("ws://127.0.0.1:7771/")
            val healthy = InProcessRelays.DEFAULT_URL
            val socketsTo = ConcurrentHashMap<NormalizedRelayUrl, AtomicInteger>()
            val flakyHub = HangsUpOnFirstEvent(hub, dropFirstConnections = 1)
            val builder =
                object : WebsocketBuilder {
                    override fun build(
                        url: NormalizedRelayUrl,
                        out: WebSocketListener,
                    ): WebSocket {
                        socketsTo.getOrPut(url) { AtomicInteger(0) }.incrementAndGet()
                        return if (url == flaky) flakyHub.build(url, out) else hub.build(url, out)
                    }
                }
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("one relay hangs up"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(healthy, flaky),
                    timeoutInSeconds = 20,
                )

            assertTrue(results.getValue(healthy).accepted)
            assertTrue(results.getValue(flaky).accepted, "the flaky relay is retried (got \"${results.getValue(flaky).message}\")")
            assertEquals(1, socketsTo.getValue(healthy).get(), "the healthy relay must keep its one socket")
            client.disconnect()
        }

    @Test
    fun retriesCanBeTurnedOff() =
        runBlocking {
            val builder = HangsUpOnFirstEvent(hub, dropFirstConnections = 1)
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("one shot only"))

            val results =
                client.publishAndCollectResults(
                    event = event,
                    relayList = setOf(InProcessRelays.DEFAULT_URL),
                    timeoutInSeconds = 8,
                    transportRetries = 0,
                )

            assertEquals(PublishResult.DISCONNECTED, results.values.single().message)
            assertEquals(1, builder.eventFramesSeen.get())
            client.disconnect()
        }

    /** A socket whose dial fails with [error], as OkHttp reports it: no open, one `onFailure`. */
    private class RefusesEveryDial(
        private val out: WebSocketListener,
        private val error: () -> Throwable,
    ) : WebSocket {
        override fun needsReconnect() = false

        override fun connect() = out.onFailure(error(), null, null)

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    /**
     * The first failed dial is retried, and the retry's own failure was taken for an echo of the
     * first: the publish sat out its whole timeout plus the retry's grace for a relay that had
     * answered twice, and then reported a disconnect instead of why.
     */
    private fun assertDeadRelayFailsFast(error: () -> Throwable) =
        runBlocking {
            val dead = RelayUrlNormalizer.normalize("ws://127.0.0.1:7779/")
            val dials = AtomicInteger(0)
            val builder =
                object : WebsocketBuilder {
                    override fun build(
                        url: NormalizedRelayUrl,
                        out: WebSocketListener,
                    ): WebSocket {
                        if (url != dead) return hub.build(url, out)
                        dials.incrementAndGet()
                        return RefusesEveryDial(out, error)
                    }
                }
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("one relay is down"))

            val started = System.nanoTime()
            val results = client.publishAndCollectResults(event, setOf(InProcessRelays.DEFAULT_URL, dead), timeoutInSeconds = 15)
            val tookMs = (System.nanoTime() - started) / 1_000_000

            assertTrue(results.getValue(InProcessRelays.DEFAULT_URL).accepted)
            val down = results.getValue(dead)
            assertTrue(down.message.startsWith(PublishResult.CANNOT_CONNECT_PREFIX), "says why it failed (got \"${down.message}\")")
            assertTrue(down.isTransportFailure)
            assertTrue(dials.get() >= 2, "still retried once")
            assertTrue(tookMs < 5_000, "took $tookMs ms")
            client.disconnect()
        }

    @Test
    fun aRelayThatRefusesTheRetryTooIsReportedAtOnce() = assertDeadRelayFailsFast { ConnectException("Connection refused") }

    /** An unresolved host is parked for minutes after its failure is reported, which undid the retry's reset. */
    @Test
    fun anUnresolvedHostIsReportedAtOnce() = assertDeadRelayFailsFast { UnknownHostException("gone.example.com") }

    /** A relay that opens and says nothing. With [resets] its socket breaks on the first `EVENT`, with no close frame. */
    private inner class SilentSocket(
        private val out: WebSocketListener,
        private val events: AtomicInteger,
        private val resets: Boolean,
    ) : WebSocket {
        override fun needsReconnect() = false

        override fun connect() = out.onOpen(1, false)

        override fun disconnect() {}

        override fun send(msg: String): Boolean {
            if (msg.startsWith("[\"EVENT\"")) {
                events.incrementAndGet()
                // On another thread, as a real socket reports its end.
                if (resets) scope.launch { out.onFailure(IOException("Connection reset"), null, null) }
            }
            return true
        }
    }

    /** Publishes to one relay whose nth socket is `sockets(n)`; returns its result and the EVENTs it was sent. */
    private fun publishOver(sockets: (dial: Int, out: WebSocketListener, events: AtomicInteger) -> WebSocket): Pair<PublishResult, Int> =
        runBlocking {
            val dials = AtomicInteger(0)
            val events = AtomicInteger(0)
            val builder =
                object : WebsocketBuilder {
                    override fun build(
                        url: NormalizedRelayUrl,
                        out: WebSocketListener,
                    ) = sockets(dials.getAndIncrement(), out, events)
                }
            val client = NostrClient(builder, scope)
            val event = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("may have landed"))
            val result = client.publishAndCollectResults(event, setOf(InProcessRelays.DEFAULT_URL), timeoutInSeconds = 5).values.single()
            client.disconnect()
            result to events.get()
        }

    /** A payment request the relay took must never read as undelivered: the caller would send it again. */
    @Test
    fun anEventThatWentOutIsNeverReportedAsCannotConnect() {
        val (result, events) =
            publishOver { dial, out, events ->
                if (dial == 0) SilentSocket(out, events, resets = true) else RefusesEveryDial(out) { ConnectException("Connection refused") }
            }
        assertEquals(1, events)
        assertEquals(PublishResult.DISCONNECTED, result.message)
    }

    @Test
    fun aRetryThatConnectsForgetsWhyTheFirstDialFailed() {
        val (result, events) =
            publishOver { dial, out, events ->
                if (dial == 0) RefusesEveryDial(out) { IOException("Connection reset") } else SilentSocket(out, events, resets = false)
            }
        assertEquals(1, events)
        assertEquals(PublishResult.DISCONNECTED, result.message)
    }

    /** The broken socket and the refused redial after it are not two failed dials: the relay is restarting. */
    @Test
    fun aRelayThatRestartsMidPublishIsWaitedFor() {
        val (result, _) =
            publishOver { dial, out, events ->
                when (dial) {
                    0 -> SilentSocket(out, events, resets = true)
                    1 -> RefusesEveryDial(out) { ConnectException("Connection refused") }
                    else -> hub.build(InProcessRelays.DEFAULT_URL, out)
                }
            }
        assertTrue(result.accepted, "got \"${result.message}\"")
    }
}
