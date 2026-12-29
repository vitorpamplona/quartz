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
package com.vitorpamplona.quartz.nip46RemoteSigner.signer

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.server.BunkerRequestProcessor
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46ConnectDecision
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46RequestAuthorizer
import com.vitorpamplona.quartz.nip46RemoteSigner.server.NostrConnectSignerService
import com.vitorpamplona.quartz.testing.RelayClientTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/**
 * A relay may pass a request on, and the signer's quick answer back, before it has opened the
 * subscription that answer is for: one that works on each frame on its own, or refuses the REQ until
 * the client signs in. Kind 24133 is ephemeral, so that answer reached nobody, and the signer ignores
 * the same request when it comes again: the request sat until it timed out.
 */
class SignerAnswerOnSlowRelayTest : RelayClientTest() {
    private val signerClient = NostrClient(hub, scope)

    /** The app's client: its relay takes [REQ_DELAY_MS] to act on a REQ, and nothing on the rest. */
    private val slowClient =
        NostrClient(
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ): WebSocket {
                    val socket = hub.build(url, out)
                    return object : WebSocket by socket {
                        override fun send(msg: String): Boolean {
                            if (!msg.startsWith("[\"REQ\"")) return socket.send(msg)
                            scope.launch {
                                delay(REQ_DELAY_MS)
                                socket.send(msg)
                            }
                            return true
                        }
                    }
                }
            },
            scope,
        )

    private object EveryoneIsPaired : Nip46RequestAuthorizer {
        override suspend fun isPaired(clientPubKey: HexKey) = true

        override suspend fun onConnect(
            clientPubKey: HexKey,
            request: BunkerRequestConnect,
        ) = Nip46ConnectDecision.Accept("ack")

        override suspend fun authorize(
            clientPubKey: HexKey,
            request: BunkerRequest,
        ) = true
    }

    private suspend fun remoteSigner(): NostrSignerRemote = newRemoteSigner(slowClient).also { it.openSubscription() }

    /** An app of a signer that listens. The app itself is not told to listen yet. */
    private suspend fun newRemoteSigner(client: NostrClient): NostrSignerRemote {
        val bunkerKeys = NostrSignerInternal(KeyPair())
        val relays = setOf(defaultRelayUrl)
        val listening = CompletableDeferred<Unit>()
        val processor = BunkerRequestProcessor(bunkerKeys, { relays }, EveryoneIsPaired) { null }
        scope.launch { NostrConnectSignerService(signerClient, bunkerKeys, processor, relays, onListening = { listening.complete(Unit) }).run() }
        withTimeout(10_000) {
            listening.await()
            signerClient.connectedRelaysFlow().first { defaultRelayUrl in it }
        }
        // The REQ is on the socket once it is connected; the relay runs it in a moment.
        delay(300)
        return NostrSignerRemote(NostrSignerInternal(KeyPair()), bunkerKeys.pubKey, relays, client)
    }

    @After
    fun closeClients() {
        signerClient.disconnect()
        slowClient.disconnect()
    }

    @Test
    fun hearsTheFirstAnswer() =
        runBlocking {
            val remote = remoteSigner()
            withTimeout(10_000) { remote.ping() }
            // Nothing to wait for once the relay listens.
            assertTrue(measureTime { withTimeout(10_000) { remote.ping() } } < REQ_DELAY_MS.milliseconds)
            remote.closeSubscription()
        }

    @Test
    fun hearsTheAnswerRightAfterAReconnect() =
        runBlocking {
            val remote = remoteSigner()
            withTimeout(10_000) { remote.ping() }
            slowClient.disconnect()
            withTimeout(10_000) { slowClient.connectedRelaysFlow().first { it.isEmpty() } }
            slowClient.connect()
            withTimeout(10_000) { remote.ping() }
            remote.closeSubscription()
        }

    /** The REQ goes out as the signer is created: its EOSE may come before the owner opens it. */
    @Test
    fun doesNotWaitForAnEoseThatCameBeforeItWasOpened() =
        runBlocking {
            val remote = newRemoteSigner(signerClient)
            delay(300)
            remote.openSubscription()
            assertTrue(measureTime { withTimeout(10_000) { remote.ping() } } < 2_000.milliseconds)
            remote.closeSubscription()
        }

    private companion object {
        const val REQ_DELAY_MS = 1_000L
    }
}
