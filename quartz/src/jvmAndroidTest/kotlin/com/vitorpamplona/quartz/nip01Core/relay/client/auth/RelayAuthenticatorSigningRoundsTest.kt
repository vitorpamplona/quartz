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
package com.vitorpamplona.quartz.nip01Core.relay.client.auth

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.testing.FakeRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One signing round per connection at a time: AUTH frames that arrive while the signer works are
 * coalesced onto the newest challenge, a request to answer the stored challenge that arrives while a
 * round declines it is signed once that round ends, an AUTH signed for a connection that has since
 * been replaced is not sent on the new one, and an authenticator attached after the connection opened
 * still answers its challenges.
 */
class RelayAuthenticatorSigningRoundsTest {
    private class CapturingClient(
        private val delegate: INostrClient = EmptyNostrClient(),
    ) : INostrClient by delegate {
        @Volatile var captured: RelayConnectionListener? = null

        override fun addConnectionListener(listener: RelayConnectionListener) {
            captured = listener
        }
    }

    private val url = NormalizedRelayUrl("wss://relay.example/")

    private fun challengesSent(relay: FakeRelayClient) = relay.sent.filterIsInstance<AuthCmd>().map { it.event.challenge() }

    @Test
    fun challengesArrivingWhileSigningAreCoalescedOntoTheNewest() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val gates = mutableListOf<CompletableDeferred<Unit>>()
            val signed = mutableListOf<String?>()
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, template, _ ->
                val gate = CompletableDeferred<Unit>().also { gates += it }
                gate.await()
                val event = user.sign(template)
                signed += event.challenge()
                listOf(event)
            }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)

            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))
            listener.onIncomingMessage(relay, "", AuthMessage("chal-2"))
            listener.onIncomingMessage(relay, "", AuthMessage("chal-3"))
            assertEquals(1, gates.size, "one signer prompt at a time, not one per AUTH frame")

            gates[0].complete(Unit)
            assertEquals(2, gates.size, "the newest challenge is signed once the first round ends")
            gates[1].complete(Unit)

            assertEquals(listOf("chal-3"), challengesSent(relay), "only the current challenge is answered")
            scope.cancel()
        }

    /**
     * The app declines a relay's challenge at connect (the signer returns nothing: the relay is not
     * approved yet), then approves it and asks for the stored challenge to be answered while that
     * declining round is still closing. The request used to be dropped as "an AUTH is in flight",
     * though the round in flight sent nothing, and the connection never signed in.
     */
    @Test
    fun aReauthenticateDuringADecliningRoundIsSignedWhenTheRoundEnds() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val declining = CompletableDeferred<Unit>()
            var approved = false
            val prompts = mutableListOf<Boolean>()
            val client = CapturingClient()
            val authenticator =
                RelayAuthenticator(client, scope) { _, template, interactive ->
                    prompts += interactive
                    if (approved) {
                        listOf(user.sign(template))
                    } else {
                        declining.await()
                        emptyList()
                    }
                }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))

            approved = true
            authenticator.reauthenticate(url)
            assertEquals(emptyList(), challengesSent(relay), "nothing is signed beside the round still running")
            declining.complete(Unit)

            assertEquals(listOf("chal-1"), challengesSent(relay), "the stored challenge is answered once the declining round ends")
            assertEquals(listOf(true, false), prompts, "and the second pass may not prompt")
            scope.cancel()
        }

    /** The same race through quartz's own trigger: an `auth-required:` CLOSED landing while the connect round declines. */
    @Test
    fun anAuthRequiredClosedDuringADecliningRoundIsSignedWhenTheRoundEnds() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val declining = CompletableDeferred<Unit>()
            var approved = false
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, template, _ ->
                if (approved) {
                    listOf(user.sign(template))
                } else {
                    declining.await()
                    emptyList()
                }
            }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))

            approved = true
            listener.onIncomingMessage(relay, "", ClosedMessage("sub", MachineReadablePrefix.AUTH_REQUIRED.format("sign in")))
            declining.complete(Unit)

            assertEquals(listOf("chal-1"), challengesSent(relay), "the refusal's request survives the declining round")
            scope.cancel()
        }

    /** A round that did answer the challenge answers a same-challenge request made while it signed: one signature, not two. */
    @Test
    fun aReauthenticateDuringAnAnsweringRoundIsNotSignedAgain() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val gate = CompletableDeferred<Unit>()
            var signCalls = 0
            val client = CapturingClient()
            val authenticator =
                RelayAuthenticator(client, scope) { _, template, _ ->
                    signCalls++
                    gate.await()
                    listOf(user.sign(template))
                }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))

            authenticator.reauthenticate(url)
            gate.complete(Unit)

            assertEquals(1, signCalls, "the round in flight already answered the challenge")
            assertEquals(listOf("chal-1"), challengesSent(relay))
            scope.cancel()
        }

    /**
     * A relay that repeats its challenge while the user's prompt for it is being declined must not
     * prompt them again: the second pass may only re-attach identities already approved.
     */
    @Test
    fun aChallengeRepeatedWhileItsPromptIsDeclinedDoesNotPromptAgain() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val declining = CompletableDeferred<Unit>()
            val prompts = mutableListOf<Boolean>()
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, _, interactive ->
                prompts += interactive
                if (prompts.size == 1) declining.await()
                emptyList()
            }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))
            declining.complete(Unit)

            assertEquals(listOf(true, false), prompts, "the repeat is re-checked without a prompt")
            assertEquals(emptyList(), challengesSent(relay))
            scope.cancel()
        }

    /**
     * A signer that failed (an ignored NIP-55 prompt, a bunker that timed out) declined nothing: the
     * refusals that arrived meanwhile would only hit the same signer again, so they are answered by
     * the round that failed, as before.
     */
    @Test
    fun refusalsQueuedBehindAFailedSignatureAreNotSignedAgain() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val failing = CompletableDeferred<Unit>()
            var signCalls = 0
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, _, _ ->
                signCalls++
                failing.await()
                throw SignerExceptions.TimedOutException("the user ignored the prompt")
            }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))
            repeat(3) { listener.onIncomingMessage(relay, "", ClosedMessage("sub-$it", MachineReadablePrefix.AUTH_REQUIRED.format("sign in"))) }
            failing.complete(Unit)

            assertEquals(1, signCalls, "one call to a signer that failed, not one more for the refusals")
            scope.cancel()
        }

    @Test
    fun anAuthSignedForAReplacedConnectionIsNotSentOnTheNewOne() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val gate = CompletableDeferred<Unit>()
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, template, _ ->
                gate.await()
                listOf(user.sign(template))
            }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            listener.onConnecting(relay)
            listener.onIncomingMessage(relay, "", AuthMessage("old-connection"))

            // The socket drops and a new one opens while the signer is still working.
            listener.onDisconnected(relay)
            listener.onConnecting(relay)
            gate.complete(Unit)

            assertEquals(emptyList(), challengesSent(relay), "the old challenge is not answered on the new connection")
            scope.cancel()
        }

    @Test
    fun anAuthenticatorAttachedAfterConnectingStillAnswers() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val user = NostrSignerInternal(KeyPair())
            val client = CapturingClient()
            RelayAuthenticator(client, scope) { _, template, _ -> listOf(user.sign(template)) }
            val listener = client.captured!!
            val relay = FakeRelayClient(url)
            // No onConnecting: the relay was already connected when the authenticator was attached.
            listener.onIncomingMessage(relay, "", AuthMessage("chal-1"))

            assertTrue(challengesSent(relay) == listOf("chal-1"), "the challenge is answered: ${challengesSent(relay)}")
            scope.cancel()
        }
}
