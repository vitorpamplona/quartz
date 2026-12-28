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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.UNLIMITED
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.time.TimeSource

/**
 * One relay's verdict on a published event: [accepted] plus the reason the
 * relay (or the transport) gave. For an accepted event [message] is whatever
 * the relay put in the OK (usually empty); for a rejection it is the NIP-01
 * machine-readable reason (`blocked: …`, `rate-limited: …`, `pow: …`), a
 * connection error, or `"no response within timeout"`.
 */
class PublishResult(
    val accepted: Boolean,
    val message: String,
    /**
     * Milliseconds from the publish to this relay's OK (true or false — a rejection
     * is still a measured round trip), or -1 when the relay never answered with an
     * OK. On an already-open socket this is an honest NIP-66 `rtt-write`.
     */
    val elapsedMs: Long = -1,
    /**
     * For a `rate-limited:` refusal that stated its back-off (NIP-01's `params`), how many
     * milliseconds the relay asked us to wait before publishing to it again; null otherwise.
     */
    val retryAfterMs: Long? = null,
) {
    /**
     * True when this failure came from the transport (never connected,
     * dropped, or silent past the timeout) rather than from the relay
     * actually answering `OK false`. Callers use this to tell "the relay
     * refused the event" apart from "the relay never weighed in".
     */
    val isTransportFailure: Boolean
        get() = !accepted && (message == NO_RESPONSE || message == DISCONNECTED || message.startsWith(CANNOT_CONNECT_PREFIX))

    companion object {
        const val NO_RESPONSE = "no response within timeout"
        const val DISCONNECTED = "disconnected before OK"
        const val CANNOT_CONNECT_PREFIX = "cannot connect: "
    }
}

/**
 * How many times a relay that answered with a transport failure rather than an
 * OK is re-sent to before the failure is reported. One retry covers the common
 * case — a socket that dropped between our EVENT frame and the relay's OK —
 * without turning a genuinely unreachable relay into a long stall, because the
 * retries share the caller's existing publish timeout.
 */
const val DEFAULT_TRANSPORT_RETRIES = 1

/**
 * Extra wall-clock granted once per retry that is actually issued.
 *
 * A retry is not free time: it starts a fresh dial-and-flush cycle at the
 * moment the relay hung up, and by then most of the caller's budget is usually
 * spent. Sharing the original deadline meant the retry was issued and then
 * timed out before the relay could answer — the publish was reported failed
 * having done the work and thrown the answer away, which is how a healthy
 * loopback relay could still cost a message a run.
 *
 * Bounded by construction: only a relay that gave a transport failure earns it,
 * and only as many times as [DEFAULT_TRANSPORT_RETRIES] allows, so the worst
 * case is the caller's timeout plus this much per retried relay rather than an
 * open-ended wait on something unreachable.
 */
const val TRANSPORT_RETRY_GRACE_MS = 5_000L

/**
 * How many `rate-limited:` refusals with a stated back-off a publish waits through per relay
 * before taking the refusal as the relay's answer. Each wait must also fit inside the caller's
 * timeout; the pool does the re-sending, and keeps the event for as many
 * ([com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolEventOutboxState.MAX_BACK_OFFS]).
 * A busy relay pacing a burst refuses an event more than once, so this is not 1 or 2.
 */
const val RATE_LIMIT_WAITS = 10

/**
 * Internal channel marker for "this relay is back up", so the wait loop — the
 * one coroutine that owns the retry bookkeeping — can re-issue a send that a
 * disconnected relay would have dropped. The NUL prefix keeps it out of reach
 * of any real relay message, and it never surfaces in a [PublishResult].
 */
private const val RECONNECTED = "\u0000publish-retry-reconnected"

/**
 * True when at least one relay in [relayList] accepted [event].
 *
 * By default this waits for every relay's verdict (or the timeout) first. Set [untilFirstAccept]
 * when one acceptance is all the caller needs: it returns at the first `OK true` instead of
 * waiting out the slowest relay. The other relays still get the event — the pool delivers it
 * regardless — only the wait for their answers is skipped.
 */
suspend fun INostrClient.publishAndConfirm(
    event: Event,
    relayList: Set<NormalizedRelayUrl>,
    timeoutInSeconds: Long = 15,
    untilFirstAccept: Boolean = false,
): Boolean = publishAndCollectResults(event, relayList, timeoutInSeconds, untilFirstAccept = untilFirstAccept).any { it.value.accepted }

/**
 * Sends an event to the given relays and waits for OK responses.
 * Returns per-relay results: relay URL -> accepted (true/false).
 * Keeps the historical contract: only relays that RESPONDED (an OK, a
 * connect failure, or a disconnect) appear — a relay that stayed silent
 * past the timeout is absent, not reported as `false`, so long-standing
 * callers that render the false entries as "rejected by" don't start
 * blaming relays that merely never answered. Prefer
 * [publishAndCollectResults] when the caller can surface the reasons.
 */
suspend fun INostrClient.publishAndConfirmDetailed(
    event: Event,
    relayList: Set<NormalizedRelayUrl>,
    timeoutInSeconds: Long = 15,
): Map<NormalizedRelayUrl, Boolean> =
    publishAndCollectResults(event, relayList, timeoutInSeconds)
        .filterValues { it.message != PublishResult.NO_RESPONSE }
        .mapValues { it.value.accepted }

/**
 * Sends an event to the given relays and waits for OK responses, keeping the
 * per-relay reason alongside the verdict. Relays that never answered inside
 * the timeout are present with `accepted = false, message = "no response
 * within timeout"`, so the result always covers the full [relayList].
 *
 * With [untilFirstAccept] the wait ends at the first `OK true`; relays that had
 * not answered by then are reported as `no response within timeout`.
 *
 * A relay that can't be reached is dialed once more ([transportRetries]) and reported as
 * `cannot connect: …` as soon as that dial fails too, without waiting out the timeout. That
 * message is a promise that the event never went out to the relay in this call: one that may have
 * received it is reported as `disconnected before OK`, whatever its later dials do.
 */
@OptIn(ExperimentalAtomicApi::class)
suspend fun INostrClient.publishAndCollectResults(
    event: Event,
    relayList: Set<NormalizedRelayUrl>,
    timeoutInSeconds: Long = 15,
    transportRetries: Int = DEFAULT_TRANSPORT_RETRIES,
    untilFirstAccept: Boolean = false,
): Map<NormalizedRelayUrl, PublishResult> {
    val resultChannel = Channel<DetailedResult>(UNLIMITED)
    val mark = TimeSource.Monotonic.markNow()

    Log.d("publishAndConfirm") { "Waiting for ${relayList.size} responses" }

    // A relay that answers one of our AUTH events `blocked:` has refused the key itself (a ban,
    // a block list), so nothing it says about the event will change. Reporting that at once beats
    // waiting out the timeout through the reconnect-and-re-AUTH loop a relay that hangs up after
    // the refusal causes.
    val authBlocks = AuthBlockTracker(relayList)

    fun reportAuthBlocked(refusal: AuthRefusal) {
        resultChannel.trySend(DetailedResult(refusal.relay, false, refusal.message, mark.elapsedNow().inWholeMilliseconds, authBlocked = true))
        Log.d("publishAndConfirm") { "Relay ${refusal.relay} refused our AUTH: ${refusal.message}" }
    }

    // Counts each relay's dials. One failed dial reports itself more than once, so only the count
    // tells the retry's own failure from another echo of the failure it answers.
    val dials = relayList.associateWith { AtomicInt(0) }

    // The last dial that opened. An open socket that breaks reports itself through the same
    // onCannotConnect as a dial that failed, and only this tells the two apart.
    val openedDial = relayList.associateWith { AtomicInt(0) }

    // Whether the event went out: from then on the relay may hold it, answer or no answer.
    val eventSent = relayList.associateWith { AtomicBoolean(false) }

    fun markOpened(relay: NormalizedRelayUrl) {
        val dial = dials[relay]?.load() ?: return
        openedDial.getValue(relay).store(dial)
    }

    val subscription =
        object : RelayConnectionListener {
            override fun onConnecting(relay: IRelayClient) {
                val _ = dials[relay.url]?.incrementAndFetch()
            }

            override fun onSent(
                relay: IRelayClient,
                cmdStr: String,
                cmd: Command,
                success: Boolean,
            ) {
                if (success) {
                    // The pool sends what it owes a relay before it announces the connection.
                    markOpened(relay.url)
                    if (cmd is EventCmd && cmd.event.id == event.id) eventSent[relay.url]?.store(true)
                }
                authBlocks.onSent(relay.url, cmd)?.let(::reportAuthBlocked)
            }

            override fun onCannotConnect(
                relay: IRelayClient,
                errorMessage: String,
            ) {
                if (relay.url in relayList) {
                    val dial = dials.getValue(relay.url).load()
                    // Dial 0 is a socket that was already open when this call began.
                    val wasOpen = openedDial.getValue(relay.url).load() == dial
                    val message = if (wasOpen) PublishResult.DISCONNECTED else PublishResult.CANNOT_CONNECT_PREFIX + errorMessage
                    resultChannel.trySend(DetailedResult(relay.url, false, message, dial = dial))
                    Log.d("publishAndConfirm") { "Error from relay ${relay.url}: $errorMessage" }
                }
            }

            override fun onDisconnected(relay: IRelayClient) {
                if (relay.url in relayList) {
                    resultChannel.trySend(DetailedResult(relay.url, false, PublishResult.DISCONNECTED, dial = dials.getValue(relay.url).load()))
                    Log.d("publishAndConfirm") { "Disconnected from relay ${relay.url}" }
                }
            }

            /**
             * A relay is only sendable once it is back up: publishing to a
             * disconnected relay dials and drops the command, so a retry has to
             * be re-issued from here rather than at the moment we noticed the
             * hang-up.
             *
             * Only while the relay is still up: [com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient]
             * flushes the outbox before it announces the connection, so a socket that hangs
             * up during its own flush reports `onDisconnected` first and this call second.
             * Taken as the retry's reconnect, that stale announcement reopened the relay to
             * the drop's echo, which then stood as the final verdict while the real retry
             * was still dialing.
             */
            override fun onConnected(
                relay: IRelayClient,
                pingMillis: Int,
                compressed: Boolean,
            ) {
                markOpened(relay.url)
                if (relay.url in relayList && relay.isConnected()) {
                    resultChannel.trySend(DetailedResult(relay.url, false, RECONNECTED))
                }
            }

            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                super.onIncomingMessage(relay, msgStr, msg)

                when (msg) {
                    is OkMessage -> {
                        // The relayList guard matters, not just the id: the same event may
                        // have been published to OTHER relays by an earlier call (probe
                        // waves, republish), and counting their late OKs here would inflate
                        // receivedResults and end the wait loop before every listed relay
                        // answered — misreporting the missing ones as NO_RESPONSE.
                        if (msg.eventId == event.id && relay.url in relayList) {
                            resultChannel.trySend(DetailedResult(relay.url, msg.success, msg.message, mark.elapsedNow().inWholeMilliseconds, msg.retryAfterMs, isAnswer = true))
                            Log.d("publishAndConfirm") { "onSendResponse Received response for ${msg.eventId} from relay ${relay.url} message ${msg.message} success ${msg.success}" }
                        } else {
                            authBlocks.onOk(relay.url, msg)?.let(::reportAuthBlocked)
                        }
                    }
                }
            }
        }

    val receivedResults =
        try {
            addConnectionListener(subscription)

            // subscribe before sending the result.
            val resultSubscription =
                coroutineScope {
                    val result =
                        async {
                            val receivedResults = mutableMapOf<NormalizedRelayUrl, PublishResult>()
                            // A relay that hung up or never connected gave no verdict on the
                            // event — it may have stored it, it may not. Re-send to that relay
                            // once (a Nostr event is idempotent under its own id, so the worst
                            // case is a duplicate the relay collapses) and keep waiting for the
                            // OK we were owed, instead of reporting a failed publish for a relay
                            // that is healthy a moment later. The retries live inside the
                            // caller's existing timeout, so nothing waits longer than before.
                            val retriesLeft = relayList.associateWith { transportRetries }.toMutableMap()
                            // A `rate-limited:` OK that names its back-off is not the relay's last
                            // word: the pool re-sends the event once the back-off passes (see
                            // NostrClient). When that fits inside the deadline, its OK is held here
                            // as provisional and the loop keeps waiting for the retry's verdict, a
                            // bounded number of times per relay. If no later verdict lands, the
                            // held refusal is what gets reported.
                            val rateLimitWaitsLeft = relayList.associateWith { RATE_LIMIT_WAITS }.toMutableMap()
                            val heldRefusals = mutableMapOf<NormalizedRelayUrl, PublishResult>()
                            // The deadline is a moving target rather than one
                            // `withTimeout` around the whole loop: issuing a retry extends it by
                            // [TRANSPORT_RETRY_GRACE_MS], because the retry needs time the
                            // original budget has already spent. Everything else about the wait
                            // is unchanged — a relay that simply never answers still falls out at
                            // the caller's timeout.
                            var deadlineMs = timeoutInSeconds * 1000
                            // Why each relay's last dial failed, for one whose retry gave no verdict.
                            val lastConnectError = mutableMapOf<NormalizedRelayUrl, String>()
                            run {
                                val awaitingReconnect = mutableMapOf<NormalizedRelayUrl, DetailedResult>()
                                // Relays that refused our AUTH `blocked:`: their verdict is final.
                                val authBlocked = mutableSetOf<NormalizedRelayUrl>()
                                while (receivedResults.size < relayList.size) {
                                    val remainingMs = deadlineMs - mark.elapsedNow().inWholeMilliseconds
                                    if (remainingMs <= 0) break
                                    val result = withTimeoutOrNull(remainingMs) { resultChannel.receive() } ?: break

                                    if (result.relay in authBlocked) continue
                                    if (result.authBlocked) {
                                        // Not over an acceptance: a relay that took the event and
                                        // then refused a later AUTH still stored it.
                                        if (receivedResults[result.relay]?.accepted != true) {
                                            receivedResults[result.relay] = PublishResult(false, result.message, result.elapsedMs)
                                        }
                                        authBlocked.add(result.relay)
                                        awaitingReconnect.remove(result.relay)
                                        heldRefusals.remove(result.relay)
                                        continue
                                    }

                                    if (result.message == RECONNECTED) {
                                        // The pool flushes what it still owes a relay as part of
                                        // coming back up, so there is nothing to re-send here —
                                        // this only reopens the relay to a fresh verdict.
                                        awaitingReconnect.remove(result.relay)
                                        lastConnectError.remove(result.relay)
                                        continue
                                    }

                                    // One dropped socket can report itself more than once
                                    // (the pool's disconnect and the relay client's both land
                                    // here). While a relay is waiting to come back those are
                                    // echoes of the drop we already answered, not new verdicts.
                                    if (result.isConnectError) lastConnectError[result.relay] = result.message
                                    val retried = awaitingReconnect[result.relay]
                                    if (retried != null) {
                                        if (result.isAnswer) {
                                            // An OK is never an echo: the drop reported may be of a socket
                                            // the pool had already replaced, whose late end comes after the
                                            // EVENT went out on the new one. That OK is the only one coming.
                                            awaitingReconnect.remove(result.relay)
                                        } else if (retried.isConnectError && result.isConnectError && result.dial > retried.dial) {
                                            // Two dials in a row could not connect: that is the
                                            // relay's verdict. (A relay that was up and hung up is
                                            // likely restarting, so a refused redial keeps waiting.)
                                            awaitingReconnect.remove(result.relay)
                                        } else {
                                            // The failed session's close comes after its error, and
                                            // some errors (an unresolved host) park the relay in
                                            // between, undoing the reset the retry asked for.
                                            if (result.dial == retried.dial) {
                                                resetBackoff(result.relay)
                                                reconnect(onlyIfChanged = true)
                                            }
                                            continue
                                        }
                                    }

                                    val currentResult = receivedResults[result.relay]
                                    // do not override a successful result, nor the reason a dial
                                    // failed with the close that follows it.
                                    if (currentResult == null ||
                                        (!currentResult.accepted && !(currentResult.isConnectError && result.message == PublishResult.DISCONNECTED))
                                    ) {
                                        receivedResults[result.relay] = PublishResult(result.success, result.message, result.elapsedMs, result.retryAfterMs)
                                    }

                                    val backOff = result.retryAfterMs
                                    if (!result.success &&
                                        backOff != null &&
                                        receivedResults[result.relay]?.accepted == false &&
                                        (rateLimitWaitsLeft[result.relay] ?: 0) > 0 &&
                                        mark.elapsedNow().inWholeMilliseconds + backOff < deadlineMs
                                    ) {
                                        rateLimitWaitsLeft[result.relay] = rateLimitWaitsLeft.getValue(result.relay) - 1
                                        heldRefusals[result.relay] = receivedResults.remove(result.relay)!!
                                        Log.d("publishAndConfirm") {
                                            "${result.relay} rate-limited ${event.id} for ${backOff}ms; waiting for the pool's retry"
                                        }
                                        continue
                                    }

                                    val recorded = receivedResults[result.relay]
                                    if (recorded != null && recorded.isTransportFailure && (retriesLeft[result.relay] ?: 0) > 0) {
                                        retriesLeft[result.relay] = retriesLeft.getValue(result.relay) - 1
                                        // Drop the provisional verdict so the loop keeps waiting
                                        // for this relay rather than treating the hang-up as its
                                        // answer. If the retry also fails we record it again and
                                        // report the transport failure as before.
                                        receivedResults.remove(result.relay)
                                        awaitingReconnect[result.relay] = result
                                        deadlineMs += TRANSPORT_RETRY_GRACE_MS
                                        Log.d("publishAndConfirm") {
                                            "Retrying ${event.id} on ${result.relay} after ${recorded.message}"
                                        }
                                        // The event is still in the pool's outbox for this relay,
                                        // so the dial is the whole job: the pool flushes what it
                                        // owes the relay once the socket is back.
                                        //
                                        // Except that a reconnect can only dial relays the pool
                                        // still holds, and a relay can leave it — the desired set
                                        // is sampled, so a snapshot taken before this publish
                                        // claimed the relay retires it, socket and all. Restoring
                                        // membership first is what keeps the retry from being a
                                        // silent no-op: issued, logged, dialing nothing, and
                                        // reported at the deadline as the hang-up we already knew
                                        // about. A no-op when the relay is still there, which is
                                        // the ordinary case.
                                        ensureInPool(result.relay)
                                        // Forgive this relay's accumulated backoff — this is a
                                        // user-visible publish waiting on it, not a background
                                        // refresh. Only this relay's: every other relay keeps its
                                        // wait, so one hang-up never wakes the relays the pool
                                        // parked (an unresolvable host waits minutes).
                                        resetBackoff(result.relay)
                                        // Only redials what is down and due: a full reconnect would
                                        // tear down every healthy socket in the pool, and ignoring
                                        // retry delays would dial every parked relay too.
                                        reconnect(onlyIfChanged = true)
                                    }

                                    if (untilFirstAccept && receivedResults[result.relay]?.accepted == true) break
                                }
                            }
                            // A relay whose last word was a transport failure and whose retry
                            // never came back inside the timeout still has to be reported: the
                            // caller promised a verdict for every listed relay, and "we retried"
                            // is not one.
                            for (relay in relayList) {
                                if (relay !in receivedResults && retriesLeft.getValue(relay) < transportRetries) {
                                    receivedResults[relay] = PublishResult(false, lastConnectError[relay] ?: PublishResult.DISCONNECTED)
                                }
                            }
                            // A relay held on a rate-limit back-off whose retry never answered:
                            // its refusal is the verdict we have.
                            heldRefusals.forEach { (relay, refusal) ->
                                if (relay !in receivedResults) receivedResults[relay] = refusal
                            }

                            receivedResults
                        }

                    publish(event, relayList)

                    result
                }

            resultSubscription.await()
        } finally {
            removeConnectionListener(subscription)
        }

    // Clean up the channel
    resultChannel.close()

    Log.d("publishAndConfirm") { "Finished with ${receivedResults.size} results" }

    // Pure construction of the promised invariant: the result covers the
    // full relayList, with never-answered relays reported as NO_RESPONSE. A failed redial does not
    // undo a send: callers read "cannot connect" as "never delivered, safe to ask again".
    return relayList.associateWith {
        val result = receivedResults[it] ?: PublishResult(false, PublishResult.NO_RESPONSE)
        if (result.isConnectError && eventSent.getValue(it).load()) PublishResult(false, PublishResult.DISCONNECTED) else result
    }
}

private class DetailedResult(
    val relay: NormalizedRelayUrl,
    val success: Boolean,
    val message: String,
    val elapsedMs: Long = -1,
    val retryAfterMs: Long? = null,
    /** An `OK false "blocked: …"` to an AUTH we sent this relay, not to the event. */
    val authBlocked: Boolean = false,
    /** The relay's `OK` for the event, true or false, not something that happened to the connection. */
    val isAnswer: Boolean = false,
    /** For a transport failure, how many times this call had seen the relay dialed by then. */
    val dial: Int = 0,
) {
    val isConnectError: Boolean get() = !success && message.startsWith(PublishResult.CANNOT_CONNECT_PREFIX)
}

private val PublishResult.isConnectError: Boolean get() = !accepted && message.startsWith(PublishResult.CANNOT_CONNECT_PREFIX)
