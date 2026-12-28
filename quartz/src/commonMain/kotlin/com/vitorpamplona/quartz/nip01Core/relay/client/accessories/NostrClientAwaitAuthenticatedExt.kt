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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.authSuccessMark
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.awaitAuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.hasAuthResponder
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/** How [awaitAuthenticated] ended for one relay. */
class PreAuthResult(
    val outcome: Outcome,
    /** The relay's or the transport's words, when there are any: why it refused, or why it was not reached. */
    val message: String? = null,
) {
    enum class Outcome {
        /** The relay accepted our AUTH on this connection, now or before the call. */
        AUTHENTICATED,

        /** Connected, but the relay sent no challenge: most ask only once a REQ needs it, or never. */
        NO_CHALLENGE,

        /** The relay challenged us and we did not get in: it refused, or nobody signed in time. */
        REFUSED,

        /** The relay was not reached in time. */
        CANNOT_CONNECT,

        /** Nothing on this client answers challenges, so no relay was dialed. */
        NO_RESPONDER,
    }

    override fun toString() = "PreAuthResult($outcome, $message)"
}

/**
 * Connects to [relays] and logs in (NIP-42) before anything is asked of them. A relay that serves
 * less to a stranger answers the first REQ of a session with what a stranger may see and an EOSE,
 * and nothing in that answer says it was cut short; logging in first is the only way not to get it.
 *
 * No REQ is sent: the relay is dialed, its challenge is awaited for [challengeWaitMs], and the
 * responder already attached to this client answers it. A relay without a challenge by then is
 * reported as [PreAuthResult.Outcome.NO_CHALLENGE]; whether to go on is the caller's decision. All
 * relays are waited for together, for at most [timeoutMs].
 *
 * The login belongs to the connection. This holds each relay only until it returns, and the client
 * drops a relay nothing wants, so hold it yourself around this call and the work that follows:
 *
 * ```
 * relays.forEach(client::keepConnected)
 * try {
 *     client.awaitAuthenticated(relays)
 *     client.fetchAll(…)
 * } finally {
 *     relays.forEach(client::releaseConnection)
 * }
 * ```
 */
suspend fun INostrClient.awaitAuthenticated(
    relays: Set<NormalizedRelayUrl>,
    timeoutMs: Long = 15_000,
    challengeWaitMs: Long = 2_000,
): Map<NormalizedRelayUrl, PreAuthResult> {
    if (!hasAuthResponder()) return relays.associateWith { PreAuthResult(PreAuthResult.Outcome.NO_RESPONDER) }

    val watcher = PreAuthWatcher(relays)
    val start = TimeSource.Monotonic.markNow()
    addConnectionListener(watcher)
    // After the listener: a relay that opens in between is seen by one of the two.
    watcher.alreadyConnected(connectedRelaysFlow().value)
    relays.forEach(::keepConnected)
    try {
        return coroutineScope {
            relays
                .map { relay ->
                    async { relay to awaitAuthenticated(relay, watcher, challengeWaitMs) { (timeoutMs - start.elapsedNow().inWholeMilliseconds).coerceAtLeast(0) } }
                }.awaitAll()
                .toMap()
        }
    } finally {
        relays.forEach(::releaseConnection)
        removeConnectionListener(watcher)
    }
}

private suspend fun INostrClient.awaitAuthenticated(
    relay: NormalizedRelayUrl,
    watcher: PreAuthWatcher,
    challengeWaitMs: Long,
    leftMs: () -> Long,
): PreAuthResult {
    // The mark counts from the start of the connection, so any success is this connection's.
    if (authSuccessMark(relay) > 0) return PreAuthResult(PreAuthResult.Outcome.AUTHENTICATED)

    val dialed = withTimeoutOrNull(leftMs()) { watcher.states.first { it[relay]?.connected == true || it[relay]?.connectError != null } }?.get(relay)
    if (dialed?.connected != true) return PreAuthResult(PreAuthResult.Outcome.CANNOT_CONNECT, dialed?.connectError)

    // A connection from before this call may have had its challenge refused already, and gets no other.
    val failedBefore = authResponders().any { it.authSnapshot(relay).phase == RelayAuthSnapshot.Phase.AUTH_FAILED }
    // One timeout around both of its stages: a challenge late in the first would get the second's in full.
    if (!failedBefore) withTimeoutOrNull(leftMs()) { awaitAuthOutcome(relay, since = 0, graceMs = challengeWaitMs) }
    if (authSuccessMark(relay) > 0) return PreAuthResult(PreAuthResult.Outcome.AUTHENTICATED)

    val state = watcher.states.value[relay]
    return if (failedBefore || state?.challenged == true) {
        PreAuthResult(PreAuthResult.Outcome.REFUSED, state?.refusal)
    } else if (state?.connected != true) {
        PreAuthResult(PreAuthResult.Outcome.CANNOT_CONNECT, state?.connectError)
    } else {
        PreAuthResult(PreAuthResult.Outcome.NO_CHALLENGE)
    }
}

private class PreAuthWatcher(
    private val relays: Set<NormalizedRelayUrl>,
) : RelayConnectionListener {
    data class State(
        val connected: Boolean = false,
        val connectError: String? = null,
        val challenged: Boolean = false,
        val refusal: String? = null,
        /** Refusals by event id: an OK can reach listeners before the `onSent` of its AUTH does. */
        val refused: Map<HexKey, String> = emptyMap(),
        val sentAuths: Set<HexKey> = emptySet(),
    )

    val states = MutableStateFlow<Map<NormalizedRelayUrl, State>>(emptyMap())

    /** Records [connected], except where a callback already said more. */
    fun alreadyConnected(connected: Set<NormalizedRelayUrl>) = states.update { known -> relays.filter { it in connected }.associateWith { State(connected = true) } + known }

    private inline fun change(
        relay: IRelayClient,
        crossinline update: (State) -> State,
    ) {
        if (relay.url in relays) states.update { it + (relay.url to update(it[relay.url] ?: State())) }
    }

    override fun onConnected(
        relay: IRelayClient,
        pingMillis: Int,
        compressed: Boolean,
    ) {
        // A socket that hangs up while the pool is still syncing reports its end first and this second.
        if (relay.isConnected()) change(relay) { it.copy(connected = true, connectError = null) }
    }

    override fun onCannotConnect(
        relay: IRelayClient,
        errorMessage: String,
    ) = change(relay) { it.copy(connected = false, connectError = errorMessage) }

    override fun onDisconnected(relay: IRelayClient) = change(relay) { it.copy(connected = false, connectError = it.connectError ?: "the relay hung up") }

    override fun onSent(
        relay: IRelayClient,
        cmdStr: String,
        cmd: Command,
        success: Boolean,
    ) {
        if (cmd is AuthCmd) change(relay) { it.copy(sentAuths = it.sentAuths + cmd.event.id, refusal = it.refused[cmd.event.id] ?: it.refusal) }
    }

    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        when (msg) {
            is AuthMessage -> {
                change(relay) { it.copy(challenged = true) }
            }

            is OkMessage if !msg.success -> {
                change(relay) { it.copy(refused = it.refused + (msg.eventId to msg.message), refusal = if (msg.eventId in it.sentAuths) msg.message else it.refusal) }
            }

            else -> {}
        }
    }
}
