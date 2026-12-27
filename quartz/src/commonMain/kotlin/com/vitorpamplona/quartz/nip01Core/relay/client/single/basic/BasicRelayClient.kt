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
package com.vitorpamplona.quartz.nip01Core.relay.client.single.basic

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.AuthChallengeWait
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.FiltersChanged
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.client.single.RelayDisconnect
import com.vitorpamplona.quartz.nip01Core.relay.client.single.SentFrames
import com.vitorpamplona.quartz.nip01Core.relay.client.single.basic.BasicRelayClient.Companion.DELAY_TO_RECONNECT_IN_SECS
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MessageDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.relay.sockets.deliverMessage
import com.vitorpamplona.quartz.nip01Core.relay.sockets.isResolverTimeout
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import com.vitorpamplona.quartz.utils.utf8Length
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException

/**
 * A base implementation for a relay client that establishes and manages a WebSocket connection to a Nostr relay.
 * This class provides fundamental connection handling, message parsing, reconnection logic, and event dispatching.
 *
 * @property url The relay's normalized URL.
 * @property socketBuilder Provides the WebSocket instance for connection.
 * @property listener Interface to notify the application of relay events and errors.
 *
 * Reconnection Strategy:
 * - Uses exponential backoff to retry connections, starting with [DELAY_TO_RECONNECT_IN_SECS].
 * - Doubles the delay between reconnection attempts in case of failure.
 * - The backoff only resets after a connection stays open for at least
 *   [STABLE_CONNECTION_IN_SECS], so relays that accept the handshake but
 *   immediately drop the socket keep backing off instead of reconnecting in a loop.
 *
 * Message Handling:
 * - Processes relay messages (e.g., `EVENT`, `EOSE`, `OK`, `AUTH`) and delegates to appropriate callbacks.
 * - Dispatches received events, notices, and subscription closures via the [listener].
 */
@OptIn(ExperimentalAtomicApi::class)
open class BasicRelayClient(
    override val url: NormalizedRelayUrl,
    val socketBuilder: WebsocketBuilder,
    val listener: RelayConnectionListener,
    val nowInSeconds: () -> Long = TimeUtils::now,
    /**
     * Per-frame decode strategy. The default fully parses every frame; pass a
     * shared [com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder]
     * (one instance across the whole pool) to skip re-parsing duplicate EVENT
     * frames that other relays/subscriptions already delivered.
     */
    val decoder: MessageDecoder = MessageDecoder.Default,
    /**
     * Holds commands while the relay's stated `rate-limited:` back-off runs. Without one the
     * relay's back-offs are not honored. A pool hands every client it builds for a relay the
     * same gate, so a back-off survives a new client; the gate sends through whichever of them
     * opened a socket last (see [markConnectionAsReady]).
     */
    private val rateLimits: RateLimitGate? = null,
) : IRelayClient {
    companion object {
        // minimum wait time to reconnect: 1 second
        const val DELAY_TO_RECONNECT_IN_SECS = 1

        // a connection must survive this long before a disconnect resets the
        // reconnect backoff. Relays that accept the handshake and then
        // immediately drop the socket would otherwise reset the backoff on
        // every onOpen and reconnect in a tight ~3s loop forever.
        const val STABLE_CONNECTION_IN_SECS = TimeUtils.ONE_MINUTE

        /** The [RelayDisconnect.reason] of a [disconnect] that gave none. */
        const val DISCONNECT_REASON = "disconnect"
    }

    @Volatile private var lastEnd: RelayDisconnect? = null

    override val lastDisconnect: RelayDisconnect? get() = lastEnd

    override val sentFrames: SentFrames? get() = if (socket == null) null else sentSoFar()

    // The current session's frames and open time, for the [RelayDisconnect] its end records.
    private val sentLock = PlatformLock()
    private var sentCount = 0L
    private var sentLargestBytes = 0
    private var sentLargestLabel: String? = null
    private var sentLastChars = 0
    private var sentLastLabel: String? = null

    @Volatile private var sessionOpenedAtMillis: Long? = null

    // Volatile: each socket's listener compares itself to it (MyWebsocketListener.owner) from the
    // transport's own threads.
    @Volatile private var socket: WebSocket? = null

    // The listener [socket] reports to: [disconnect] marks on it that this session's end is ours.
    @Volatile private var sessionListener: MyWebsocketListener? = null

    // True if it has received the onOpen call from the socket.
    // @Volatile: written on the serialized socket-callback thread, read from the
    // relay-pool/timer thread (see RelayLoadingCursors for the same pattern).
    @Volatile private var isReady: Boolean = false
    private var usingCompression: Boolean = false

    // keeps increasing the delay to connect when errors happen.
    // This avoids the constant desire to connect when the server is
    // having trouble or offline. @Volatile: read on the pool thread in
    // connectAndSyncFiltersIfDisconnected, written on the socket-callback thread.
    @Volatile private var lastConnectTentativeInSeconds: Long = 0L // the beginning of time.

    @Volatile private var delayToConnectInSeconds = DELAY_TO_RECONNECT_IN_SECS

    // when the current connection became ready; used to decide if the
    // connection was stable enough to reset the backoff on disconnect.
    @Volatile private var connectedAtInSeconds: Long = 0L

    // Makes sure only one socket is open for each url
    private var connectingMutex = AtomicBoolean(false)

    // Orders a new [socket] being set by [connect] against an old session's end clearing it:
    // without it, a late end that found no socket could clear the one [connect] had just set,
    // leaving that socket open, unowned and never closed.
    private val sessionLock = PlatformLock()

    // A fresh connection replays every subscription and pending EVENT from onOpen
    // (INostrClient.syncFilters, through [sendFromSync]). Commands sent through the normal paths
    // while that replay runs are held and sent right after it, in order: otherwise a REQ
    // registered while the socket was opening could reach the relay after an EVENT sent once it
    // was up, and an ephemeral answer to that EVENT (a NIP-46 reply, kind 24133) would reach
    // nobody. [replayGate] guards only the flag and the queue; no I/O or callback runs under it.
    private val replayGate = PlatformLock()

    @Volatile private var replaying = false
    private val heldDuringReplay = ArrayList<Command>()

    /**
     * What the replay running now has sent: each REQ and COUNT by its id, and the ids of its
     * EVENTs. A subscribe, count or publish made as the socket opens is registered in time for the
     * replay and then sends its command as well, which is held here: sent after the replay, the
     * relay served the whole REQ (or was sent the EVENT) a second time. One the relay has refused
     * is taken out ([forgetAnswered]). Under [replayGate]; empty between replays.
     */
    private val replayedReqs = HashMap<String, List<Filter>>()
    private val replayedCounts = HashMap<String, List<Filter>>()
    private val replayedEvents = HashSet<HexKey>()

    // NIP-42: a relay whose NIP-11 document says `auth_required` sends its challenge as soon as the
    // connection opens, and a client waits for it before a REQ or an EVENT. On those the hold above
    // lasts until the challenge arrives (or its time runs out), and the replay itself is queued too,
    // apart, to still go out first.
    internal var challengeWait: AuthChallengeWait? = null

    @Volatile private var awaitingChallenge = false
    private val heldReplay = ArrayList<Command>()
    private var challengeTimeout: Job? = null

    fun isConnectionStarted(): Boolean = socket != null

    override fun isConnected(): Boolean = socket != null && isReady

    override fun needsToReconnect() = socket?.needsReconnect() ?: true

    override fun connect() {
        // Transport gate: skip the dial when the builder reports this relay's transport
        // isn't ready (e.g. a Tor-routed relay while Tor's SOCKS port isn't up). Returning
        // here before the mutex/socket/onConnecting means no doomed dial and no backoff
        // growth; a later reconnect pass (fired when the transport becomes ready) will dial.
        if (!socketBuilder.canConnect(url)) return

        // If there is a connection, don't wait.
        if (connectingMutex.exchange(true)) {
            return
        }

        try {
            // The finally below frees the mutex: freed here too, it could be taken by another dial
            // in between, freed under it, and let a third one open a second socket.
            if (socket != null) return

            listener.onConnecting(this)

            lastConnectTentativeInSeconds = nowInSeconds()

            startSession()
            val listenerForSocket = MyWebsocketListener()
            val newSocket = socketBuilder.build(url, listenerForSocket)
            listenerForSocket.owner = newSocket
            sessionListener = listenerForSocket
            sessionLock.withLock { socket = newSocket }
            newSocket.connect()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val typeName = e::class.simpleName
            val detail = e.message?.let { "$it ($typeName)" } ?: (typeName ?: "unknown error")
            listener.onCannotConnect(this, "Error when trying to connect: $detail")
            recordEnd(RelayDisconnect.Side.TRANSPORT, null, e.message, typeName)
            listener.onDisconnected(this)
            dontTryAgainForALongTime()
            markConnectionAsClosed()
        } finally {
            connectingMutex.store(false)
        }
    }

    inner class MyWebsocketListener : WebSocketListener {
        /**
         * The socket this listener was built for. A socket may now deliver its last messages and
         * its end after the relay closed it (BasicOkHttpWebSocket drains what it had received),
         * and a reconnect pass may already have replaced it by then: what an old socket says must
         * not reach the new session, where a late EOSE would end the new REQ's page early.
         */
        @Volatile var owner: WebSocket? = null

        /** True while [owner] is still this relay's socket. */
        private fun isCurrent() = owner === socket

        /** True when a newer socket replaced [owner]; an end with no socket at all is still ours. */
        private fun isReplaced() = socket != null && owner !== socket

        /**
         * Closes this session on the relay client unless a newer socket replaced it, as one step
         * against [connect]: true when it did. Checked and cleared separately, a [connect] between
         * the two had its new socket cleared by this old session's end.
         */
        private fun closeSession(): Boolean =
            sessionLock.withLock {
                val current = socket
                if (current != null && current !== owner) {
                    false
                } else {
                    markConnectionAsClosed()
                    true
                }
            }

        // A socket reports one terminal callback, but a [disconnect] answering a failure may add a
        // close report of its own: the first end is the session's.
        private val ended = AtomicBoolean(false)

        /** Set by [disconnect] on the session it closes: the end that follows is ours, for this reason. */
        @Volatile var closingReason: String? = null

        /** Records this session's end, once: ours when [disconnect] closed it, else [side]'s. */
        private fun ended(
            side: RelayDisconnect.Side,
            code: Int?,
            reason: String?,
            errorType: String? = null,
        ) {
            if (!ended.compareAndSet(false, true)) return
            val ours = closingReason
            if (ours != null) {
                recordEnd(RelayDisconnect.Side.CLIENT, null, ours, null)
            } else {
                recordEnd(side, code, reason, errorType)
            }
        }

        override fun onOpen(
            pingMillis: Int,
            compression: Boolean,
        ) {
            val wait = challengeWait?.takeIf { it.expects(url) }
            // One step against [disconnect]: a session dropped just before must not be marked
            // ready, or the next one would read as connected while it is still dialing.
            val current =
                sessionLock.withLock {
                    if (isCurrent()) {
                        sessionOpenedAtMillis = TimeUtils.nowMillis()
                        replayGate.withLock {
                            forgetReplayed()
                            replaying = true
                            awaitingChallenge = wait != null
                        }
                        markConnectionAsReady(compression)
                        true
                    } else {
                        false
                    }
                }
            if (!current) {
                // Dropped while it was dialing, and opened anyway: nobody else will close it.
                owner?.disconnect()
                return
            }
            try {
                listener.onConnected(this@BasicRelayClient, pingMillis, compression)
            } finally {
                if (wait == null) releaseHeldDuringReplay() else limitChallengeWait(wait, owner)
            }
        }

        /**
         * Guarded: what the listener throws is logged here, so a socket that doesn't catch it
         * keeps delivering (a custom socket, a Swift one over QuartzKit). Quartz's own sockets
         * catch it themselves and call [onMessageUnguarded] instead (see [deliverMessage]).
         */
        override suspend fun onMessage(text: String) {
            try {
                onMessageUnguarded(text)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                Log.e("BasicRelayClient", "Listener failed on a message from ${url.url}", e)
            }
        }

        /**
         * [onMessage] without the guard, for sockets that catch and log what it throws. The
         * listener call is the last thing this does, outside any try: a suspend function whose
         * suspend calls are all tail calls gets no continuation of its own, and this runs once per
         * relay message.
         */
        internal suspend fun onMessageUnguarded(text: String) {
            if (!isCurrent()) return
            val msg = decodeOrNull(text) ?: return
            // Before the listener: a refusal's back-off must hold what the listener re-sends.
            rateLimits?.onIncoming(msg)
            if (replaying) forgetAnswered(msg)
            if (awaitingChallenge && msg is AuthMessage) endChallengeWait()
            return listener.onIncomingMessage(this@BasicRelayClient, text, msg)
        }

        /** The message, or null to drop the frame: unparseable, or a forged copy the decoder caught. */
        private fun decodeOrNull(text: String): Message? =
            try {
                val decoder = decoder
                // The caching decoder learns which relay sent each copy, to attribute forgeries.
                if (decoder is CachingEventDecoder) decoder.decodeFrom(text, url) else decoder.decode(text)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                // doesn't expose parsing errors to lib users as errors
                Log.e("BasicRelayClient", "Failure to parse message from ${url.url}: $text", e)
                null
            }

        override fun onClosed(
            code: Int,
            reason: String,
        ) {
            if (isReplaced()) return
            if (!closeSession()) return
            ended(RelayDisconnect.Side.RELAY, code, reason)
            listener.onDisconnected(this@BasicRelayClient)
        }

        override fun onFailure(
            t: Throwable,
            code: Int?,
            response: String?,
        ) {
            // socket is already closed
            // socket?.disconnect()
            if (isReplaced()) return

            if (socket == null) {
                // comes from the disconnect action, or from a transport failing before it handed back a socket.
                ended(RelayDisconnect.Side.TRANSPORT, code, failureText(t, response), t::class.simpleName)
                listener.onDisconnected(this@BasicRelayClient)
            } else {
                // Before the disconnect below, whose own close report is this same end.
                ended(RelayDisconnect.Side.TRANSPORT, code, failureText(t, response), t::class.simpleName)
                // This session's socket, never whatever [socket] holds by now.
                owner?.disconnect()

                // suppression rules below must match the raw message; displayMsg is for listener output only.
                // Always include the exception's class name: message text is
                // localized and inconsistent across platforms, but the type
                // (SocketTimeoutException / UnknownHostException / SSLHandshakeException /
                // ConnectException …) is stable and lets listeners classify a failure
                // reliably — a busy relay (timeout) vs a dead one (bad domain / TLS).
                val msg = t.message
                val typeName = t::class.simpleName
                val displayMsg = if (msg != null) "$msg ($typeName)" else (typeName ?: "unknown error")

                // checks if this is an actual failure. Closing the socket generates an onFailure as well.
                // ignore tor errors.
                if (msg == null ||
                    (
                        !msg.startsWith("failed to connect to /127.0.0.1") &&
                            msg != "Socket closed" &&
                            msg != "Socket is closed" &&
                            // OkHttp spells it with one L (RealCall throws
                            // IOException("Canceled")). "Cancelled" never matched, so
                            // client-initiated cancels were being reported as connection
                            // failures and inflating the relay.connfails counter.
                            msg != "Canceled"
                    )
                ) {
                    if (code != null || response != null) {
                        listener.onCannotConnect(this@BasicRelayClient, "Server Misconfigured. Response: $code $response. Exception: $displayMsg")
                    } else {
                        listener.onCannotConnect(this@BasicRelayClient, "WebSocket Failure: $displayMsg")
                    }
                } else {
                    // ignore local disconnect requests and tor errors
                    // listener.onServerError(this@BasicRelayClient, Error("Ignored Error $code $response. Exception: ${t.message}"))
                }

                // Failures disconnect the relay, unless a reconnect already replaced this session.
                if (!closeSession()) return

                // A name that does not resolve is not a busy relay, it is very likely a relay
                // whose domain is gone (lapsed registration, decommissioned host). Doubling
                // from 1s wastes ~10 dials climbing to the ceiling it was always going to
                // reach, so go there directly — same treatment as an HTTP upgrade rejection.
                //
                // Matching on the type name rather than the message because message text is
                // localized and inconsistent across platforms ("Unable to resolve host ..."
                // on Android, "nodename nor servname provided" on others), while the class is
                // stable. This is why onCannotConnect appends it, see above.
                //
                // Safe to be this eager only because the verdict is cheap to revisit: a DNS
                // answer is a property of the network, not of the relay (a captive portal or a
                // filtering resolver forges NXDOMAIN; Tor resolves at the exit node instead),
                // and both a network-identity change and a transport/Tor change clear the
                // backoff outright — see IRelayClient.resetBackoff.
                //
                // Except a resolver that did not answer, which throws the same type: a pool
                // reconnecting at once can overrun it, and five minutes per relay is the cost
                // of a burst, not of a dead domain. That one takes the ordinary backoff.
                val unresolvedHost = typeName == "UnknownHostException" && !isResolverTimeout(msg)

                if (code != null || unresolvedHost || t.message?.endsWith("Host unreachable") == true) {
                    dontTryAgainForALongTime()
                }

                listener.onDisconnected(this@BasicRelayClient)
            }
        }
    }

    fun markConnectionAsReady(usingCompression: Boolean) {
        // Bound on open, not on creation: a pool racing to create a client for one URL builds
        // a loser that is thrown away unconnected, and bound at creation it could take the
        // gate from the client that owns the socket, leaving every release written nowhere.
        rateLimits?.bind(::write)
        this.isReady = true
        this.usingCompression = usingCompression
        this.connectedAtInSeconds = nowInSeconds()

        // The backoff delay is NOT reset here: a relay that accepts the
        // handshake and then immediately fails would defeat the exponential
        // backoff on every cycle. It resets in markConnectionAsClosed once
        // the session proves stable (see STABLE_CONNECTION_IN_SECS).
    }

    fun markConnectionAsClosed() {
        // resets any extra delays added while offline, but only if the
        // session was stable; flapping relays keep their growing backoff.
        if (isReady && nowInSeconds() - connectedAtInSeconds >= STABLE_CONNECTION_IN_SECS) {
            this.delayToConnectInSeconds = DELAY_TO_RECONNECT_IN_SECS
        }

        this.socket = null
        this.isReady = false
        this.usingCompression = false
        dropChallengeWait()
        rateLimits?.onDisconnected()
    }

    override fun disconnect(reason: String) {
        markClosing(reason)
        disconnect()
    }

    override fun disconnect() {
        markClosing(DISCONNECT_REASON)
        val closing = socket
        closing?.disconnect()
        // After the close report: an explicit disconnect is not an error, so whatever that report
        // did to the backoff, prepare to reconnect as soon as requested. Only when there was a
        // session to end, though: a relay already down (a failed dial, backing off) keeps its
        // backoff, or every disconnect-connect cycle of the client (each trip to the background)
        // redialed every dead relay in the pool at once.
        //
        // One step against [connect]: another thread may have dialed again since the close report,
        // and clearing that socket would leave it open with no one to read or close it.
        sessionLock.withLock {
            val current = socket
            if (current != null && current !== closing) return
            if (closing != null) {
                lastConnectTentativeInSeconds = 0L
                delayToConnectInSeconds = DELAY_TO_RECONNECT_IN_SECS
            }
            connectedAtInSeconds = 0L
            socket = null
            isReady = false
            usingCompression = false
            dropChallengeWait()
            rateLimits?.onDisconnected()
        }
    }

    override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) {
        if (connectingMutex.load()) return

        if (isConnectionStarted()) {
            // A socket already exists. Normally leave it alone, but if it was opened for the wrong
            // transport — e.g. the relay's Tor classification changed since (a clearnet relay now routed
            // through the Tor proxy, or vice-versa) — tear it down and rebuild on the current transport.
            // Without this an in-flight dial on the wrong transport can never be preempted: a still-
            // connecting socket leaves isConnectionStarted() true (so the old guard skipped it) yet
            // isConnected() false (so RelayPool.reconnectIfNeedsTo's connected-relay branch never runs),
            // and the request blocks until that hung dial finally times out.
            if (socket?.needsReconnect() == true) {
                disconnect()
                connect()
            }
            return
        }

        // Waiting for the transport (Tor not up yet) is not a failed dial: checked here, before the
        // backoff grows, since connect() returns at the same check without dialing. Growing it on
        // every pass while Tor started doubled the wait the relay then served once Tor was up.
        if (!socketBuilder.canConnect(url)) return

        // The exponential backoff: dials once its delay since the last attempt has passed.
        if (ignoreRetryDelays || nowInSeconds() > lastConnectTentativeInSeconds + delayToConnectInSeconds) {
            upRelayDelayToConnect()
            connect()
        }
    }

    override fun resetBackoff() {
        // Same two fields disconnect() clears, but deliberately not the socket: a relay
        // that is currently connected must keep its session. This only forgives the wait
        // a disconnected relay would otherwise serve out.
        delayToConnectInSeconds = DELAY_TO_RECONNECT_IN_SECS
        lastConnectTentativeInSeconds = 0L
    }

    // The gate in connectAndSyncFiltersIfDisconnected opens once now > last + delay.
    override fun secondsUntilReconnect(): Long = (lastConnectTentativeInSeconds + delayToConnectInSeconds + 1 - nowInSeconds()).coerceAtLeast(0)

    /** Doubles the backoff, up to five minutes: doubling while under it went from 256 s to 512 s. */
    fun upRelayDelayToConnect() {
        delayToConnectInSeconds = minOf(delayToConnectInSeconds * 2, TimeUtils.FIVE_MINUTES)
    }

    fun dontTryAgainForALongTime() {
        delayToConnectInSeconds = TimeUtils.FIVE_MINUTES
    }

    override fun sendOrConnectAndSync(cmd: Command) {
        if (isConnectionStarted()) {
            if (isReady && cmd.isValid()) {
                sendIfConnected(cmd)
            }
        } else {
            connectAndSyncFiltersIfDisconnected()
        }
    }

    override fun sendIfConnected(cmd: Command) {
        if (socket == null) return
        if (replaying && holdDuringReplay(cmd)) return
        sendNow(cmd)
    }

    /**
     * [sendOrConnectAndSync] for the connection's replay: never held behind it (see [replayGate]),
     * only with it, for the challenge it waits for.
     */
    override fun sendFromSync(cmd: Command) {
        if (isConnectionStarted()) {
            if (isReady && cmd.isValid()) {
                if (replaying) noteReplayed(cmd)
                if (awaitingChallenge && holdReplay(cmd)) return
                sendNow(cmd)
            }
        } else {
            connectAndSyncFiltersIfDisconnected()
        }
    }

    private fun sendNow(cmd: Command) {
        if (socket == null) return
        // Held while the relay's back-off for its type runs; the gate sends it when due.
        if (rateLimits?.admit(cmd) == false) return
        write(cmd)
    }

    /** Queues [cmd] behind a replay still running; false once it is over and [cmd] may go now. */
    private fun holdDuringReplay(cmd: Command): Boolean =
        replayGate.withLock {
            if (replaying) heldDuringReplay.add(cmd)
            replaying
        }

    /**
     * Sends what was held during the replay, batch by batch, and ends the hold only when the queue
     * is empty under the gate: a command held while the last batch was going out is sent after it,
     * and one sent once the hold has ended follows everything that was held.
     */
    private fun releaseHeldDuringReplay() {
        while (true) {
            val batch =
                replayGate.withLock {
                    if (heldReplay.isEmpty() && heldDuringReplay.isEmpty()) {
                        replaying = false
                        forgetReplayed()
                        null
                    } else {
                        ArrayList(heldReplay).also { batch ->
                            heldDuringReplay.filterTo(batch) { !wasReplayed(it) }
                            heldReplay.clear()
                            heldDuringReplay.clear()
                        }
                    }
                } ?: return
            batch.forEach(::sendNow)
        }
    }

    /** Remembers [cmd] as sent by the replay, for [wasReplayed]. */
    private fun noteReplayed(cmd: Command) =
        replayGate.withLock {
            when (cmd) {
                is ReqCmd -> {
                    replayedReqs[cmd.subId] = cmd.filters
                }

                is CountCmd -> {
                    replayedCounts[cmd.queryId] = cmd.filters
                }

                is CloseCmd -> {
                    replayedReqs.remove(cmd.subId)
                    replayedCounts.remove(cmd.subId)
                }

                is EventCmd -> {
                    replayedEvents.add(cmd.event.id)
                }

                else -> {}
            }
        }

    /**
     * Whether the replay already sent what [held] says. Held commands are asked about in the order
     * they will go out: a CLOSE, or a REQ with other filters, makes the sub's next REQ news again.
     * Under [replayGate].
     */
    private fun wasReplayed(held: Command): Boolean =
        when (held) {
            is ReqCmd -> {
                replayedReqs.stillSays(held.subId, held.filters)
            }

            is CountCmd -> {
                replayedCounts.stillSays(held.queryId, held.filters)
            }

            is CloseCmd -> {
                replayedReqs.remove(held.subId)
                replayedCounts.remove(held.subId)
                false
            }

            is EventCmd -> {
                held.event.id in replayedEvents
            }

            else -> {
                false
            }
        }

    /** Whether the replay's command for [id] asked [filters]; forgets it if not. */
    private fun HashMap<String, List<Filter>>.stillSays(
        id: String,
        filters: List<Filter>,
    ): Boolean {
        val replayed = this[id] ?: return false
        if (!FiltersChanged.needsToResendRequest(replayed, filters)) return true
        remove(id)
        return false
    }

    /**
     * [msg] ended something the replay sent, while the replay still runs: the same command again is
     * a retry (after a `rate-limited:` back-off, or the app's own) and has to go out. Skipped as a
     * copy of the replay's, it left a subscription marked in flight that the relay never saw.
     */
    private fun forgetAnswered(msg: Message) {
        when (msg) {
            is ClosedMessage -> {
                replayGate.withLock {
                    replayedReqs.remove(msg.subId)
                    replayedCounts.remove(msg.subId)
                }
            }

            is OkMessage -> {
                replayGate.withLock { replayedEvents.remove(msg.eventId) }
            }

            else -> {}
        }
    }

    /** Under [replayGate]. */
    private fun forgetReplayed() {
        replayedReqs.clear()
        replayedCounts.clear()
        replayedEvents.clear()
    }

    /** Queues [cmd] of the replay until the challenge; false once nothing waits and [cmd] may go now. */
    private fun holdReplay(cmd: Command): Boolean =
        replayGate.withLock {
            if (awaitingChallenge) heldReplay.add(cmd)
            awaitingChallenge
        }

    /** Ends the wait for the challenge of [session] when its time runs out, if it is still on. */
    private fun limitChallengeWait(
        wait: AuthChallengeWait,
        session: WebSocket?,
    ) {
        val timeout =
            wait.scope.launch {
                delay(wait.timeoutMs)
                if (socket === session) endChallengeWait()
            }
        val ended =
            replayGate.withLock {
                challengeTimeout = if (awaitingChallenge) timeout else null
                !awaitingChallenge
            }
        if (ended) timeout.cancel()
    }

    /** The challenge arrived, or won't: sends the replay, then what was held behind it. */
    private fun endChallengeWait() {
        val timeout =
            replayGate.withLock {
                if (!awaitingChallenge) return
                awaitingChallenge = false
                challengeTimeout.also { challengeTimeout = null }
            }
        timeout?.cancel()
        releaseHeldDuringReplay()
    }

    /** The connection ended while waiting: what it held is replayed by the next one. */
    private fun dropChallengeWait() {
        val timeout =
            replayGate.withLock {
                if (!awaitingChallenge) return
                awaitingChallenge = false
                replaying = false
                heldReplay.clear()
                heldDuringReplay.clear()
                forgetReplayed()
                challengeTimeout.also { challengeTimeout = null }
            }
        timeout?.cancel()
    }

    /** Puts [cmd] on the socket. False when there is no socket to put it on. */
    private fun write(cmd: Command): Boolean {
        val socket = socket ?: return false
        // Through the command, not the mapper: an EVENT carrying its own JSON is sent as it is.
        val msg = cmd.toJson()
        noteSent(msg, cmd.label())
        val success = socket.send(msg)
        listener.onSent(this@BasicRelayClient, msg, cmd, success)
        return success
    }

    /**
     * Marks the session being closed as ending by our hand, keeping a reason already given. On the
     * session, so it cannot label another one; a session the relay already ended keeps the
     * relay's end, which its socket reports on the disconnect.
     */
    private fun markClosing(reason: String) {
        val closing = socket ?: return
        if (closing.endedByPeer()) return
        sessionListener?.let { if (it.closingReason == null) it.closingReason = reason }
    }

    /** A new dial: its session starts with nothing sent. */
    private fun startSession() {
        sentLock.withLock {
            sentCount = 0
            sentLargestBytes = 0
            sentLargestLabel = null
            sentLastChars = 0
            sentLastLabel = null
        }
        sessionOpenedAtMillis = null
    }

    private fun noteSent(
        msg: String,
        label: String,
    ) {
        val chars = msg.length
        // A char encodes to at most 3 UTF-8 bytes, so a frame that cannot beat the largest is never scanned.
        val couldBeLargest =
            sentLock.withLock {
                sentCount++
                sentLastChars = chars
                sentLastLabel = label
                3L * chars > sentLargestBytes
            }
        if (!couldBeLargest) return
        val bytes = utf8Length(msg)
        sentLock.withLock {
            if (bytes > sentLargestBytes) {
                sentLargestBytes = bytes
                sentLargestLabel = label
            }
        }
    }

    private fun sentSoFar(): SentFrames = sentLock.withLock { if (sentCount == 0L) SentFrames.NONE else SentFrames(sentCount, sentLargestBytes, sentLargestLabel, sentLastChars, sentLastLabel) }

    private fun failureText(
        t: Throwable,
        response: String?,
    ): String? = listOfNotNull(t.message, response).joinToString(" ").ifEmpty { null }

    private fun recordEnd(
        side: RelayDisconnect.Side,
        code: Int?,
        reason: String?,
        errorType: String?,
    ) {
        lastEnd = RelayDisconnect(side, code, reason, errorType, TimeUtils.nowMillis(), sessionOpenedAtMillis, sentSoFar())
    }
}
