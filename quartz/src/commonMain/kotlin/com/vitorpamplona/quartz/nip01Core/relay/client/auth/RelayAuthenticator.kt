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

import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.cache.LargeCache
import com.vitorpamplona.quartz.utils.concurrent.ioDispatcher
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * A NIP-42 responder's view of where each relay's authentication stands.
 *
 * Implemented by [RelayAuthenticator], which registers itself on its client
 * ([INostrClient.addAuthResponder]) so code that only holds the client — the fetch
 * accessories, say — can ask two questions it otherwise could not:
 *
 *  1. *Is anyone answering AUTH at all?* Waiting out an `auth-required:` refusal is
 *     only ever correct when something can actually answer the challenge; with no
 *     responder attached the wait is pure dead time.
 *  2. *Has this relay's challenge resolved?* See [awaitAuthOutcome] — that is what
 *     lets a refused fetch end on the AUTH's verdict instead of on a timeout.
 */
interface IAuthStatus {
    fun hasFinishedAuthentication(relay: NormalizedRelayUrl): Boolean

    /**
     * Per-relay AUTH state. Default: a constant empty map, so an implementation that
     * only tracks [hasFinishedAuthentication] still compiles and simply reports every
     * relay as [RelayAuthSnapshot.Phase.IDLE].
     */
    val authStateFlow: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>>
        get() = NO_AUTH_STATE

    /** Where [relay]'s NIP-42 exchange stands right now. */
    fun authSnapshot(relay: NormalizedRelayUrl): RelayAuthSnapshot = authStateFlow.value[relay] ?: RelayAuthSnapshot.IDLE

    companion object {
        /**
         * Shared so the default [authStateFlow] getter allocates nothing — it is read on
         * every fetch that touches an auth-gated relay.
         */
        val NO_AUTH_STATE: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>> = MutableStateFlow(persistentMapOf<NormalizedRelayUrl, RelayAuthSnapshot>()).asStateFlow()
    }
}

object EmptyIAuthStatus : IAuthStatus {
    override fun hasFinishedAuthentication(relay: NormalizedRelayUrl) = true
}

class RelayAuthenticator(
    val client: INostrClient,
    val scope: CoroutineScope = CoroutineScope(ioDispatcher + SupervisorJob()),
    /**
     * Signs the auth template for every currently-logged-in account and returns the signed events.
     * The [relay] parameter allows callers to check per-relay auth policy before signing.
     * Returns an empty list to skip authentication for this relay.
     *
     * [interactive] is true for a fresh relay AUTH challenge (the signer MAY surface a user
     * prompt for an undecided relay) and false for an automatic re-auth triggered by an
     * `auth-required:` CLOSED (the signer must NOT prompt — it may only re-attach identities
     * that are already approved, such as ledger-ALLOW accounts and derived stream keys).
     */
    val signWithAllLoggedInUsers: suspend (relay: NormalizedRelayUrl, EventTemplate<RelayAuthEvent>, interactive: Boolean) -> List<RelayAuthEvent>,
) : IAuthStatus {
    /**
     * Parent of every signing coroutine, under the host's [scope]. [destroy] cancels it so an
     * AUTH still waiting on the signer never goes out afterwards, without cancelling [scope]
     * itself, which the host may share with everything else.
     */
    private val signingJob = SupervisorJob(scope.coroutineContext[Job])
    private val signingScope = CoroutineScope(scope.coroutineContext + signingJob)

    // Connection callbacks fire on the per-relay OkHttp dispatcher thread, so
    // this state is mutated concurrently — LargeCache wraps a platform-tuned
    // concurrent map (ConcurrentSkipListMap on jvmAndroid, StripedHashMap on native).
    //
    // This stays mutable because RelayAuthStatus carries an LruCache that has
    // to be addressable from the dispatcher thread. The Compose-observable
    // view of the same data is published on [authStateFlow] below, sourced
    // from RelayAuthStatus.snapshot().
    private val authStatus = LargeCache<NormalizedRelayUrl, RelayAuthStatus>()

    /** The challenge each relay was last re-authenticated on because of an EOSE `"auth"` hint. */
    private val authHintRetried = LargeCache<NormalizedRelayUrl, String>()

    /** The live connection per relay, so [reauthenticate] can reach it by URL. */
    private val connections = LargeCache<NormalizedRelayUrl, IRelayClient>()

    private val _authStateFlow = MutableStateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>>(persistentMapOf())

    /**
     * Per-relay AUTH state as an immutable Compose-stable snapshot map.
     *
     * Downstream consumers (UI banner, retry queue, indexer-fan-out gate)
     * subscribe to this flow instead of polling [authStatus] directly.
     * Identity changes on every mutation, so [kotlinx.coroutines.flow.distinctUntilChanged]
     * downstream and Compose `@Immutable` skipping both work correctly.
     */
    override val authStateFlow: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>> = _authStateFlow.asStateFlow()

    private fun publishSnapshot(relayUrl: NormalizedRelayUrl) {
        val status = authStatus.get(relayUrl)
        _authStateFlow.update { current ->
            if (status == null) current.removing(relayUrl) else current.putting(relayUrl, status.snapshot())
        }
    }

    private val clientListener =
        object : RelayConnectionListener {
            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                when (msg) {
                    is AuthMessage -> authenticate(relay, msg.challenge, interactive = true)
                    is OkMessage -> checkAuthResults(relay, msg)
                    is ClosedMessage -> reauthenticateIfAuthRequired(relay, msg)
                    is EoseMessage -> reauthenticateIfAuthHinted(relay, msg)
                }
            }

            override fun onConnecting(relay: IRelayClient) {
                connections.put(relay.url, relay)
                authStatus.put(relay.url, RelayAuthStatus())
                publishSnapshot(relay.url)
            }

            override fun onDisconnected(relay: IRelayClient) {
                // The late end of a client the pool already replaced: the login below is its successor's.
                val current = connections.get(relay.url)
                if (current != null && current !== relay) return
                connections.remove(relay.url)
                authStatus.remove(relay.url)
                authHintRetried.remove(relay.url)
                publishSnapshot(relay.url)
            }
        }

    /**
     * [relay]'s status, created if the connection opened before this authenticator was attached:
     * only [RelayConnectionListener.onConnecting] used to create it, so an authenticator attached
     * to a client whose relays were already up never answered their challenges.
     */
    private fun statusFor(relay: IRelayClient): RelayAuthStatus {
        authStatus.get(relay.url)?.let { return it }
        connections.put(relay.url, relay)
        return authStatus.getOrCreate(relay.url) { RelayAuthStatus() }
    }

    private fun authenticate(
        relay: IRelayClient,
        challenge: String,
        interactive: Boolean,
    ) {
        val status = statusFor(relay)
        // Store the challenge so a later `auth-required:` CLOSED can reuse it (NIP-42).
        status.rememberChallenge(challenge)
        // One round per connection: a challenge that arrives while one signs is queued, and the
        // newest is signed when that round ends. One coroutine per AUTH frame put a signer prompt
        // up for every frame of a relay that re-challenges.
        if (!status.beginRound(challenge, interactive)) {
            publishSnapshot(relay.url)
            return
        }
        // Open the SIGNING window here — synchronously, before the coroutine is launched
        // and before this callback returns. The `auth-required:` CLOSED that lands us here
        // was already delivered to subscription listeners (NostrClient dispatches those
        // ahead of connection listeners), so a fetch reacting to it looks at this state
        // right after we return. Marking inside the launch would leave a scheduling-width
        // hole in which the relay reads as "nobody is answering" and the fetch gives up on
        // an AUTH that was about to be signed.
        status.signingStarted()
        publishSnapshot(relay.url)
        signingScope.launch {
            var current = challenge
            var prompt = interactive
            var finished = false
            try {
                while (true) {
                    signAndSend(relay, status, current, prompt)
                    val next = status.endRound() ?: break
                    current = next.first
                    prompt = next.second
                }
                finished = true
            } finally {
                if (!finished) status.abandonRound()
                // Closes the SIGNING window on EVERY exit — an AUTH sent, an empty list
                // (the responder declining this relay), a signer timeout, a throw, or
                // cancellation. Anyone waiting on the outcome is unblocked by the publish;
                // leaving it open on a decline is what would turn "refused" back into the
                // indefinite silence this whole state exists to end.
                status.signingFinished()
                publishSnapshot(relay.url)
                // An AUTH of this round may have been accepted while later identities were signing.
                resyncIfSettled(relay)
            }
        }
    }

    /**
     * Signs [challenge] with every logged-in identity and sends the AUTHs, as long as [status] is
     * still [relay]'s connection and [challenge] its newest challenge: the status is the one the
     * challenge arrived on, captured before signing. Read again after signing, a reconnect during a
     * slow signature sent the old connection's AUTH on the new one.
     */
    private suspend fun signAndSend(
        relay: IRelayClient,
        status: RelayAuthStatus,
        challenge: String,
        interactive: Boolean,
    ) {
        // Relay auth is automatic and not user-initiated. Signing can fail in
        // benign, expected ways — e.g. an external NIP-55 signer prompt that the
        // user ignores surfaces as SignerExceptions.TimedOutException. Those must
        // never escape this fire-and-forget launch: the host's scope may not carry
        // a CoroutineExceptionHandler (viewModelScope, rememberCoroutineScope, …),
        // so an uncaught throwable here crashes the whole app. Swallow + log them.
        try {
            val ev = RelayAuthEvent.build(relay.url, challenge)
            val signed = signWithAllLoggedInUsers(relay.url, ev, interactive)
            if (signed.isEmpty()) status.declinedRound()
            signed.forEach { authEvent ->
                // destroy() may have run while the signer worked. A signer that
                // returns without suspending never hits a cancellation point, so
                // check here: no AUTH may go out after destroy().
                currentCoroutineContext().ensureActive()
                // The connection was replaced, or the relay sent a newer challenge (queued, and
                // signed next): this AUTH answers nothing the relay still asks.
                if (authStatus.get(relay.url) !== status || status.lastChallenge() != challenge) return
                // only send replies to new challenges to avoid infinite loop:
                if (status.saveAuthSubmission(authEvent)) {
                    relay.sendIfConnected(AuthCmd(authEvent))
                    publishSnapshot(relay.url)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerExceptions) {
            Log.d("RelayAuthenticator") { "Could not sign auth for ${relay.url}: ${e.message}" }
        } catch (e: Exception) {
            Log.w("RelayAuthenticator", "Failed to authenticate with ${relay.url}", e)
        }
    }

    /**
     * NIP-42: a relay sends the challenge only in an `AUTH` message, never in a `CLOSED`.
     * When a REQ is refused with an `auth-required:` CLOSED (e.g. a Concord channel-plane
     * REQ mounted after the control plane folded and revealed new stream keys), the relay
     * does NOT re-issue a challenge — the client is expected to reuse the one already stored
     * for the connection. Re-run the sign/send pass with that challenge: [saveAuthSubmission]
     * dedups by (pubkey, challenge), so only identities we haven't AUTHed on this challenge
     * yet (the folded-in keys) are actually sent — a no-op once they all are, so no loop.
     * A relay that asks for the login in words of its own ([MachineReadablePrefix.asksForLogin])
     * is answered the same way.
     */
    private fun reauthenticateIfAuthRequired(
        relay: IRelayClient,
        msg: ClosedMessage,
    ) {
        if (!MachineReadablePrefix.asksForLogin(msg.message)) return
        authStatus.get(relay.url)?.let { oweResyncIfRefusedLate(it, "REQ ${msg.subId}") }
        reauthenticateWithStoredChallenge(relay)
        // Nothing to sign (no round started) and nothing in flight: the re-send goes now.
        resyncIfSettled(relay)
    }

    /**
     * A frame sent before the AUTH and refused `auth-required:` only after the AUTH was accepted.
     * The re-sync an accepted AUTH runs skips frames still in flight, since a relay that answers
     * in order refuses those before the AUTH's `OK`. khatru answers each frame on its own
     * goroutine, so the refusal can land after that re-sync, and the REQ or EVENT stayed dead for
     * the rest of the connection. Owes the connection one more re-sync (it re-sends what is
     * refused for want of AUTH), at most once per frame and challenge.
     */
    private fun oweResyncIfRefusedLate(
        status: RelayAuthStatus,
        frame: String,
    ) {
        if (status.hasAcceptedAuth() && status.firstLateRefusal(frame)) status.oweResync()
    }

    /**
     * NIP-67 / NIP-42: an `EOSE` carrying the `"auth"` hint says the relay may hold more
     * matches for this subscription if we authenticate. The relay MUST have sent its
     * `AUTH` challenge before that EOSE, so the challenge is already stored and the normal
     * [authenticate] pass has usually run on it. This takes the same path as an
     * `auth-required:` CLOSED: re-attach any approved identity not yet sent on that
     * challenge (never prompting), and let the AUTH's `OK` → [INostrClient.syncFilters]
     * re-send the REQ so the relay can serve what it held back. Deduped per
     * (pubkey, challenge) and skipped while an AUTH is in flight, so it cannot loop.
     */
    private fun reauthenticateIfAuthHinted(
        relay: IRelayClient,
        msg: EoseMessage,
    ) {
        if (!msg.needsAuth()) return
        // A relay that keeps refusing us may tag EVERY EOSE with "auth". Unlike a CLOSED, the
        // subscription is still answered, so there is no refusal to recover from — one retry
        // per challenge is enough, and it spares an external signer a pass per subscription.
        val challenge = authStatus.get(relay.url)?.lastChallenge() ?: return
        if (authHintRetried.get(relay.url) == challenge) return
        authHintRetried.put(relay.url, challenge)
        reauthenticateWithStoredChallenge(relay)
    }

    /**
     * Re-runs the sign/send pass on [relay]'s stored challenge, never prompting: for an identity
     * approved after the relay's challenge was answered without it (a permission the user granted
     * from a dialog that did not hold up the rest of that answer). The AUTH's `OK` then re-sends the
     * refused REQs. A no-op with no live connection, no stored challenge, or an AUTH in flight.
     * Called while a round signs, it is queued behind it, and signed without a prompt when that round
     * returned no AUTH: the app declined the relay at its challenge and approved it while that answer
     * was closing.
     */
    fun reauthenticate(relay: NormalizedRelayUrl) {
        reauthenticateWithStoredChallenge(connections.get(relay) ?: return)
    }

    private fun reauthenticateWithStoredChallenge(relay: IRelayClient) {
        val status = authStatus.get(relay.url) ?: return
        // Coalesce the burst: a relay refuses EVERY currently-open sub with its own `auth-required`
        // CLOSED, so a single missing identity yields many CLOSEDs at once. Re-signing on each would
        // re-hit an external (NIP-55) signer for every ledger-ALLOW account. Skip while an AUTH is
        // still in flight — the OK of the one we already sent runs [checkAuthResults] → syncFilters,
        // which re-drives the refused REQ; if it's still refused, that fresh CLOSED re-auths then.
        //
        // A signature is not instantaneous, and that half of "in flight" is the signing round's to
        // coalesce: [authenticate] queues this request behind a round still signing, and
        // [RelayAuthStatus.endRound] drops it unless that round declined the same challenge. The relay
        // challenges at connect and refuses the first REQ before the signature comes back, so starting
        // a second pass there was a second user-facing prompt on a NIP-55/NIP-46 signer. See
        // RelayAuthenticatorReauthOnClosedTest.aSlowSignatureIsNotSignedTwiceForOneChallenge. A round
        // that returned no AUTH (the app declining a relay it had not approved yet) answered nothing,
        // so the request is signed when it ends: skipping it lost the approval that landed while the
        // decline closed, and the connection never signed in. See
        // RelayAuthenticatorSigningRoundsTest.aReauthenticateDuringADecliningRoundIsSignedWhenTheRoundEnds.
        // A round that has just closed is still finishing for an instant, with no round open to queue
        // behind: what it answered is not signed again then.
        if (!status.hasFinishedAllAuths()) return
        val challenge = status.lastChallenge() ?: return
        if (status.answeredByClosingRound(challenge)) return
        authenticate(relay, challenge, interactive = false)
    }

    private fun checkAuthResults(
        relay: IRelayClient,
        msg: OkMessage,
    ) {
        val status = authStatus.get(relay.url) ?: return
        if (!msg.success && !status.isAuthEvent(msg.eventId) && MachineReadablePrefix.parse(msg.message) == MachineReadablePrefix.AUTH_REQUIRED) {
            // An EVENT's refusal, picked up by the resyncIfSettled below.
            oweResyncIfRefusedLate(status, "EVENT ${msg.eventId}")
        }
        val transitioned = status.checkAuthResults(msg.eventId, msg.success)
        // Publish even on failure transitions so the UI can clear "AUTHENTICATING"
        // banners and reflect AUTH_FAILED state.
        publishSnapshot(relay.url)
        // The OK of an AUTH: renew all subscriptions and resend all outgoing events, once per
        // round. Every logged-in identity answers the challenge, and re-syncing on each accepted
        // AUTH sent every refused event once per identity, the copies racing on the relay (one
        // applied, the rest answered `duplicate:`). So the re-sync waits until the round's last
        // AUTH is answered and nothing is still being signed.
        if (transitioned) status.oweResync()
        if (!resyncIfSettled(relay) && transitioned) {
            // An AUTH the relay never answers would hold the round open: re-sync anyway after a grace.
            signingScope.launch {
                delay(RESYNC_GRACE_MS)
                if (authStatus.get(relay.url) === status && status.takeResync()) client.syncAfterAuth(relay)
            }
        }
    }

    /** The re-sync an accepted AUTH is owed, once no AUTH of [relay]'s round is pending or being signed. */
    private fun resyncIfSettled(relay: IRelayClient): Boolean {
        val status = authStatus.get(relay.url) ?: return false
        if (status.hasFinishedAllAuths() && !status.isSigning() && status.takeResync()) {
            client.syncAfterAuth(relay)
            return true
        }
        return false
    }

    override fun hasFinishedAuthentication(relay: NormalizedRelayUrl) = authStatus.get(relay)?.hasFinishedAllAuths() != false

    init {
        Log.d("RelayAuthenticator", "Init, Subscribe")
        client.addConnectionListener(clientListener)
        // Publishes "AUTH is being answered on this client" so accessories can decide
        // whether waiting out an `auth-required:` refusal is worth anything.
        client.addAuthResponder(this)
    }

    private companion object {
        /** How long an accepted AUTH waits for the rest of its round before re-syncing anyway. */
        const val RESYNC_GRACE_MS = 3_000L
    }

    fun destroy() {
        // makes sure to run
        Log.d("RelayAuthenticator", "Destroy, Unsubscribe")
        client.removeConnectionListener(clientListener)
        client.removeAuthResponder(this)
        signingJob.cancel()
    }
}
