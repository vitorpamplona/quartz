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
package com.vitorpamplona.quartz.nip01Core.relay.client.accessories

import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.testing.RelayClientTest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue

class AwaitAuthenticatedTest : RelayClientTest() {
    private val gated = AuthGatedRelayHarness.URL

    private suspend fun AuthGatedRelayHarness.outcome(
        timeoutMs: Long = 10_000,
        challengeWaitMs: Long = 1_000,
    ) = client.awaitAuthenticated(setOf(gated), timeoutMs, challengeWaitMs).getValue(gated).outcome

    @Test
    fun logsInWithoutAskingForAnything() =
        runBlocking {
            AuthGatedRelayHarness(signDelayMs = 300).use { harness ->
                val reqs = AtomicInteger()
                harness.client.addConnectionListener(
                    object : RelayConnectionListener {
                        override fun onSent(
                            relay: IRelayClient,
                            cmdStr: String,
                            cmd: Command,
                            success: Boolean,
                        ) {
                            if (cmd is ReqCmd) reqs.incrementAndGet()
                        }
                    },
                )
                harness.client.keepConnected(gated)
                assertEquals(PreAuthResult.Outcome.AUTHENTICATED, harness.outcome())
                assertEquals(0, reqs.get())
                // The login is the connection's: asked again, the answer is there already.
                assertEquals(PreAuthResult.Outcome.AUTHENTICATED, harness.outcome(timeoutMs = 50))
                harness.client.releaseConnection(gated)
            }
        }

    @Test
    fun aChallengeNobodySignsIsRefused() =
        runBlocking {
            AuthGatedRelayHarness(signer = null).use { assertEquals(PreAuthResult.Outcome.REFUSED, it.outcome()) }
        }

    @Test
    fun withoutAResponderNothingIsDialed() =
        runBlocking {
            AuthGatedRelayHarness(attachAuthenticator = false).use {
                val (outcome, took) = measureTimedValue { it.outcome() }
                assertEquals(PreAuthResult.Outcome.NO_RESPONDER, outcome)
                assertTrue(took.inWholeMilliseconds < 500, "took $took")
            }
        }

    @Test
    fun anOpenRelaySendsNoChallenge() =
        runBlocking {
            val authenticator = RelayAuthenticator(client, scope) { _, _, _ -> emptyList() }
            val result = client.awaitAuthenticated(setOf(defaultRelayUrl), timeoutMs = 10_000, challengeWaitMs = 300)
            assertEquals(PreAuthResult.Outcome.NO_CHALLENGE, result.getValue(defaultRelayUrl).outcome)
            authenticator.destroy()
        }

    /** A relay that opens and then does what [afterOpen] says, on a socket of its own. */
    private fun scripted(afterOpen: suspend (WebSocketListener) -> Unit) =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ) = object : WebSocket {
                override fun needsReconnect() = false

                override fun connect() {
                    out.onOpen(1, false)
                    scope.launch { afterOpen(out) }
                }

                override fun disconnect() {}

                override fun send(msg: String) = true
            }
        }

    /** The time left when the challenge comes is what remains of the timeout, not another full one. */
    @Test
    fun aLateChallengeDoesNotStretchTheTimeout() =
        runBlocking {
            val client =
                NostrClient(
                    scripted {
                        delay(900)
                        it.onMessage("""["AUTH","late"]""")
                    },
                    scope,
                )
            val authenticator =
                RelayAuthenticator(client, scope) { _, _, _ ->
                    delay(10_000)
                    emptyList()
                }
            val (result, took) = measureTimedValue { client.awaitAuthenticated(setOf(defaultRelayUrl), timeoutMs = 1_200, challengeWaitMs = 1_200) }
            assertEquals(PreAuthResult.Outcome.REFUSED, result.getValue(defaultRelayUrl).outcome)
            assertTrue(took.inWholeMilliseconds < 1_700, "took $took")
            authenticator.destroy()
            client.disconnect()
        }

    /** A relay that opens and hangs up before a challenge is not one that wants no login. */
    @Test
    fun aRelayThatHangsUpIsNotAnOpenRelay() =
        runBlocking {
            val hangsUp =
                NostrClient(
                    scripted {
                        delay(100)
                        it.onClosed(1001, "going away")
                    },
                    scope,
                )
            val authenticator = RelayAuthenticator(hangsUp, scope) { _, _, _ -> emptyList() }
            val result = hangsUp.awaitAuthenticated(setOf(defaultRelayUrl), timeoutMs = 5_000, challengeWaitMs = 500).getValue(defaultRelayUrl)
            assertEquals(PreAuthResult.Outcome.CANNOT_CONNECT, result.outcome)
            authenticator.destroy()
            hangsUp.disconnect()
        }
}
