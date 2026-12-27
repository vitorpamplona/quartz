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
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.server.BunkerRequestProcessor
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46ConnectDecision
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46RequestAuthorizer
import com.vitorpamplona.quartz.nip46RemoteSigner.server.NostrConnectSignerService
import com.vitorpamplona.quartz.testing.RelayClientTest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A signer that names a new relay, over real in-process relays. */
class SwitchRelaysVerifiedTest : RelayClientTest() {
    private val oldRelay = defaultRelayUrl
    private val newRelay = RelayUrlNormalizer.normalize("ws://127.0.0.1:7771/")
    private val signerClient = NostrClient(hub, scope)
    private val bunkerKeys = NostrSignerInternal(KeyPair())
    private val switched = CopyOnWriteArrayList<Set<NormalizedRelayUrl>>()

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

    /** Starts a signer listening on [listeningOn] that tells its client to move to [newRelay]. */
    private fun remoteSigner(listeningOn: Set<NormalizedRelayUrl>): NostrSignerRemote {
        val processor = BunkerRequestProcessor(bunkerKeys, { listeningOn }, EveryoneIsPaired) { setOf(newRelay) }
        scope.launch { NostrConnectSignerService(signerClient, bunkerKeys, processor, listeningOn).run() }
        return NostrSignerRemote(NostrSignerInternal(KeyPair()), bunkerKeys.pubKey, setOf(oldRelay), client, onRelaysSwitched = { switched += it })
            .also { it.openSubscription() }
    }

    @After
    fun closeSignerClient() = signerClient.disconnect()

    @Test
    fun movesToARelayTheSignerAnswersOn() =
        runBlocking {
            val remote = remoteSigner(setOf(oldRelay, newRelay))
            assertEquals(setOf(newRelay), remote.switchRelaysVerified(timeoutMs = 10_000))
            assertEquals(setOf(newRelay), remote.relays)
            assertEquals(listOf(setOf(newRelay)), switched)
            remote.ping()
            remote.closeSubscription()
        }

    @Test
    fun staysWhereTheSignerAnswersWhenTheNewRelayDoesNot() =
        runBlocking {
            val remote = remoteSigner(setOf(oldRelay))
            assertNull(remote.switchRelaysVerified(timeoutMs = 1_000))
            assertEquals(setOf(oldRelay), remote.relays)
            assertEquals(emptyList(), switched)
            remote.ping() // throws when nobody answers
            remote.closeSubscription()
        }

    /** The second try fits inside a short timeout too, or one lost answer would keep a signer that moved. */
    @Test
    fun asksTwiceWithinAShortTimeout() =
        runBlocking {
            val sent = AtomicInteger()
            client.addConnectionListener(
                object : RelayConnectionListener {
                    override fun onSent(
                        relay: IRelayClient,
                        cmdStr: String,
                        cmd: Command,
                        success: Boolean,
                    ) {
                        if (relay.url == newRelay && cmd is EventCmd && success) sent.incrementAndGet()
                    }
                },
            )
            val remote = remoteSigner(setOf(oldRelay))
            assertNull(remote.switchRelaysVerified(timeoutMs = 2_000))
            assertEquals(2, sent.get())
            remote.closeSubscription()
        }
}
