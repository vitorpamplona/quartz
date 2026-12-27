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
package com.vitorpamplona.quartz.nip01Core.relay.client

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.IAuthStatus
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.AuthChallengeWait
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolCounts
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolEventOutbox
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolRequests
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayPool
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.withoutUnmatchable
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.client.single.basic.RateLimitGate
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MessageDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.utils.cache.LargeCache
import com.vitorpamplona.quartz.utils.concurrent.ioDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/**
 * The INostrClient manages Nostr relay operations, subscriptions, and event delivery. It maintains:
 * - A RelayPool for managing connections to a collection of Nostr relays
 * - Active subscriptions tracking through PoolSubscriptionRepository
 * - An event outbox for managing unsent events and retry logic
 * - Automatic relay pool reconciliation based on subscription and event needs
 *
 * Core responsibilities include:
 * - Initializing and managing relay connections using WebSocket builders
 * - Coordinating subscription state across multiple relays
 * - Handling event and filter resending when relays disconnect and reconnect
 * - Aggregating relay status from the pool's state flow
 * - Maintaining listeners for propagating relay events and state changes
 *
 * Features:
 * - Reactive updating of relay sets based on subscription and outbox activity
 * - Relayer reconnection strategy that processes pending requests
 * - Filter comparison logic to detect significant subscription changes and avoid redundant requests
 * - Integration with RelayStats for tracking relay performance
 * - Thread-safe reconnection methods using coroutine flows
 *
 * The class combines flows from active subscriptions and the event outbox to ensure relays
 * are connected to all necessary endpoints. It also listens to relay state changes to update
 * subscriptions and message retries when connections are re-established.
 */
class NostrClient(
    private val websocketBuilder: WebsocketBuilder,
    private val parentScope: CoroutineScope = CoroutineScope(ioDispatcher + SupervisorJob()),
    /**
     * Per-frame decode strategy shared by every relay connection. Pass a
     * [com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder]
     * to skip re-parsing duplicate EVENT frames (the same event arriving via
     * another subscription or another relay reuses the already-parsed Event;
     * dispatch semantics are unchanged).
     */
    private val decoder: MessageDecoder = MessageDecoder.Default,
) : INostrClient,
    RelayConnectionListener,
    AutoCloseable {
    /** Scope for all subscriptions. */
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob())

    /**
     * Whether a relay promises a NIP-42 challenge on connecting: its NIP-11 document says
     * `limitation.auth_required`. The client doesn't read those documents, so the app answers, from
     * what it has at hand (this runs as each connection opens, so it can't wait for a fetch).
     *
     * On such a relay everything a new connection has to say waits for the challenge, as NIP-42
     * asks, for at most a few seconds. Defaults to no relay.
     */
    @Volatile
    var expectsAuthChallenge: (NormalizedRelayUrl) -> Boolean = { false }

    private val relayPool: RelayPool =
        RelayPool(
            websocketBuilder,
            this,
            decoder,
            scope,
            object : RateLimitGate.Owner {
                override fun onHeld(
                    relay: NormalizedRelayUrl,
                    cmd: Command,
                ) {
                    if (cmd is ReqCmd) activeRequests.onHeld(relay, cmd)
                }

                override fun onRelease(
                    relay: NormalizedRelayUrl,
                    held: Command,
                ): Command? = if (held is ReqCmd) activeRequests.refreshHeld(relay, held) else held
            },
        ).also { it.challengeWait = AuthChallengeWait(scope) { url -> expectsAuthChallenge(url) } }

    private val activeRequests: PoolRequests = PoolRequests()
    private val activeCounts: PoolCounts = PoolCounts()
    private val eventOutbox: PoolEventOutbox = PoolEventOutbox()

    // Copy-on-write sets, swapped whole: registration is rare, while [listeners] is read on
    // every relay message. The swap is a compare-and-set (`update`), not `x = x.plus(y)`:
    // registrations race — every publish, COUNT and negentropy pass adds and removes its own
    // listener from an IO thread — and a plain read-modify-write loses one of two concurrent
    // writes, leaving a caller deaf to its own OKs (it waits out its timeout) or a removed
    // listener running on every message for good.
    // Arrays, not a Set: iterating a Set allocates an iterator, and messages are dispatched per
    // relay message. [ConnectionListeners.forMessages] leaves out the listeners that never read
    // messages (IgnoresRelayMessages), so a client whose only listeners are those dispatches an
    // EVENT without touching them.
    private val listeners = MutableStateFlow(ConnectionListeners.NONE)

    /** Runs [action] on every connection listener, without allocating (an indexed loop over the snapshot). */
    private inline fun forEachListener(action: (RelayConnectionListener) -> Unit) {
        val snapshot = listeners.value.all
        for (i in snapshot.indices) action(snapshot[i])
    }

    /** As [forEachListener], over the listeners that read relay messages. */
    private inline fun forEachMessageListener(action: (RelayConnectionListener) -> Unit) {
        val snapshot = listeners.value.forMessages
        for (i in snapshot.indices) action(snapshot[i])
    }

    // Same shape: registration happens a handful of times at wiring, while reads happen on
    // every fetch that meets an auth-gated relay.
    private val authResponders = MutableStateFlow(setOf<IAuthStatus>())

    // controls the state of the client in such a way that if it is active
    // new filters will be sent to the relays and a potential reconnect can
    // be triggered.
    // Default: STARTS active
    //
    // A StateFlow (not a plain Boolean) so the keep-alive loop below can
    // suspend without any scheduled timer while the client is inactive —
    // e.g. the whole time the app sits in the background after the host
    // calls [disconnect].
    private val isActiveFlow = MutableStateFlow(true)

    /** Relays [keepConnected] holds, with how many holds each has; wanted like a subscription's. */
    private val keptRelays = MutableStateFlow(mapOf<NormalizedRelayUrl, Int>())

    /**
     * Whatches for any changes in the relay list from subscriptions or outbox
     * and updates the relayPool as needed.
     *
     * Reacts to changes rather than sampling: `sample()` runs a ticker for as long as it is
     * collected, so every client woke the scheduler every 300 ms for its whole life, idle or
     * after [disconnect] (issue #166). Here a change waits [RELAY_SET_COALESCE_MS] before it
     * reaches the pool, as it did under the sample, and [conflate] folds whatever lands in that
     * window into the one update. No timer runs while the sets stand still.
     */
    private val allRelays =
        combine(
            activeRequests.desiredRelays,
            activeCounts.relays,
            eventOutbox.relays,
            keptRelays,
        ) { reqs, counts, outbox, kept ->
            reqs + counts + outbox + kept.keys
        }.conflate()
            .onEach {
                // Waits before acting, not after: a relay dropped and wanted again within the
                // window (an unsubscribe followed by a resubscribe) keeps its socket instead of
                // being closed and redialed. The changes landing meanwhile conflate into one.
                delay(RELAY_SET_COALESCE_MS)
                // The emission only says when to look. What the pool keeps is read now, and read
                // again before each drop: a publish that came in after the emission has already sent
                // its EVENT on the socket a stale set would close, losing that EVENT's OK until
                // the keep-alive sweep redialed (a minute, measured on a one-at-a-time publisher).
                val added = relayPool.updatePool(wantedRelays(), ::isWanted)
                // A relay the pool takes back in has work waiting (a REQ, a COUNT or an EVENT the
                // outbox still holds), and joining the pool does not dial it.
                if (added && isActive()) reconnect(onlyIfChanged = true)
            }.stateIn(
                scope,
                SharingStarted.Eagerly,
                wantedRelays(),
            )

    /** Every relay a subscription, a count, a pending publish or a [keepConnected] wants, as of now. */
    private fun wantedRelays(): Set<NormalizedRelayUrl> = activeRequests.desiredRelays.value + activeCounts.relays.value + eventOutbox.relays.value + keptRelays.value.keys

    /** [wantedRelays] for one relay, without building the union. */
    private fun isWanted(relay: NormalizedRelayUrl): Boolean =
        relay in activeRequests.desiredRelays.value ||
            relay in activeCounts.relays.value ||
            relay in eventOutbox.relays.value ||
            relay in keptRelays.value

    // Reconnects all relays that may have disconnected
    override fun connect() {
        isActiveFlow.value = true
        relayPool.connect()
        // The pool dials only relays whose backoff has run out: each of the others is asked
        // again the moment it does, rather than at the next keep-alive sweep. A relay still
        // dialing needs no retry (its failure schedules one in onDisconnected): asking for every
        // wanted relay launched one coroutine per relay on each foreground.
        relayPool.relaysWaitingToRedial().forEach { if (isWanted(it.url)) retryWhenBackoffEnds(it) }
    }

    override fun disconnect() {
        isActiveFlow.value = false
        relayPool.disconnect()
        // The host is putting us down (typically the app backgrounding). Whatever the
        // decoder cached has no dedup value left across that gap, but it would keep
        // costing memory for the whole background stretch, so release it now rather
        // than leaving a timer running to do it later.
        decoder.clearCache()
    }

    override fun isActive() = isActiveFlow.value

    class Reconnect(
        val onlyIfChanged: Boolean,
        val ignoreRetryDelays: Boolean,
    ) {
        /** The request that does both: a full reconnect wins over a routine one, and so does ignoring retry delays. */
        fun mergedWith(other: Reconnect) =
            Reconnect(
                onlyIfChanged = onlyIfChanged && other.onlyIfChanged,
                ignoreRetryDelays = ignoreRetryDelays || other.ignoreRetryDelays,
            )
    }

    // Starts on the routine reconnect: a full one at the first tick redialed what a subscription made at start had dialed.
    val refreshConnection = MutableStateFlow(Reconnect(onlyIfChanged = true, ignoreRetryDelays = false))

    /**
     * Every [reconnect] since the debounce last fired, merged. The debounce only delivers
     * the last value, so without this a routine `reconnect(true)` from a subscribe landing
     * within 200 ms of a full reconnect (a network change) would replace it.
     */
    private val pendingReconnect = MutableStateFlow<PendingReconnect?>(null)

    /** Requests waiting to run, as the [merged] one that does them all; [last] is the newest of them. */
    private class PendingReconnect(
        val merged: Reconnect,
        val last: Reconnect,
    )

    /** The newest request already acted on, whose own emission has nothing left to do. */
    private var servedReconnect: Reconnect? = null

    /**
     * Waits for a quiet [RECONNECT_QUIET_MS] after [first], for at most [RECONNECT_MAX_WAIT_MS].
     *
     * Every subscribe, count and publish asks for a reconnect, and a plain `debounce` starts over on
     * each: a client doing one of them more often than every 200 ms never reconnected a relay that
     * had dropped, until the keep-alive sweep up to a minute later.
     */
    private suspend fun settleReconnects(first: Reconnect) {
        val started = TimeSource.Monotonic.markNow()
        var last = first
        while (true) {
            val left = RECONNECT_MAX_WAIT_MS - started.elapsedNow().inWholeMilliseconds
            if (left <= 0) return
            last = withTimeoutOrNull(minOf(left, RECONNECT_QUIET_MS)) { refreshConnection.first { it !== last } } ?: return
        }
    }

    val debouncingConnection =
        refreshConnection
            .onEach { emitted ->
                if (emitted === servedReconnect) return@onEach
                settleReconnects(emitted)
                // One that lands after the wait ended is taken here too, so what was served is what
                // was taken and not what the wait saw: its emission would reconnect a second time.
                val pending = pendingReconnect.getAndUpdate { null }
                servedReconnect = pending?.last ?: emitted
                val request = pending?.merged ?: emitted
                // A reconnect asked for just before the host called disconnect() (a subscribe as
                // the app backgrounds) must not dial once the client is inactive.
                if (!isActive()) return@onEach
                if (request.onlyIfChanged) {
                    relayPool.reconnectIfNeedsTo(request.ignoreRetryDelays)
                } else {
                    relayPool.disconnect()
                    // disconnect() starts a relay that had a session on a fresh backoff, but a
                    // relay already down (a failed dial) keeps its own, and connect() respects it.
                    // Ignoring retry delays is the caller saying those failures belong to a network
                    // that is gone (wifi to cellular, a resume): without this, a relay that had
                    // failed DNS stayed down for up to five minutes on the new network.
                    if (request.ignoreRetryDelays) relayPool.resetBackoff()
                    relayPool.connect()
                }
            }.stateIn(
                scope,
                SharingStarted.Eagerly,
                false,
            )

    /**
     * Periodically wakes up disconnected relays. Without this, a relay
     * that hit a long backoff (5 min, e.g. host unreachable or a server
     * error code) would stay disconnected forever in the absence of any
     * subscription change. The per-relay [BasicRelayClient] backoff still
     * gates the actual reconnect attempt, so dead relays are not hammered.
     *
     * While the client is inactive (the host called [disconnect], e.g. the
     * app moved to the background) the loop suspends on [isActiveFlow]
     * instead of ticking: no timer fires at all until [connect] flips the
     * flag back, saving periodic CPU wake-ups for the whole background
     * stretch.
     */
    private val keepAliveJob =
        scope.launch {
            while (true) {
                isActiveFlow.first { it }
                delay(KEEP_ALIVE_INTERVAL_MS)
                if (this@NostrClient.isActive()) {
                    relayPool.reconnectIfNeedsTo(ignoreRetryDelays = false)
                }
            }
        }

    /**
     * Ages out the decoder's cache on a clock.
     *
     * A caching decoder bounds what it holds by capacity, which caps the cost during a
     * burst but never ends it: its generations only rotate inside an insert, so a
     * client that drops to a trickle keeps everything from the initial burst forever.
     *
     * Deliberately NOT idle-triggered. Measured on device: relays keep pushing events
     * down open subscriptions indefinitely, so the decoder is never idle in the sense
     * of "saw no frames" — an idle check returned false on every tick across 240s of
     * a flat heap. Aging unconditionally is what actually releases the memory.
     *
     * Ids survive one tick and die on the next, so [DECODER_AGE_OUT_MS] bounds their
     * lifetime at ~2x that. Suspends on [isActiveFlow] like [keepAliveJob], so no timer
     * fires while the client is down — [disconnect] clears outright on the way there.
     *
     * 30s is measured, not guessed. Sweeping the interval on device and comparing hit
     * rate at a matched ~19k frames (runs pull different volumes, so raw endpoints are
     * not comparable):
     *
     * ```
     *   tick    hit rate   parses   ids still cached at rest
     *    10s      44.9%    10,663      ~2
     *    30s      58.5%     7,569      ~2
     *    60s      60.4%     7,520      ~3
     *   120s      60.6%     7,555     7,438  (one tick in 3 min -> never releases)
     * ```
     *
     * Hit rate saturates by 30s, so a shorter tick only buys re-parses (10s costs 41%
     * more), and a longer one only holds memory. The knee is where the tick stops being
     * the binding constraint and [CachingEventDecoder.capacity] takes over: at the
     * observed ~400 frames/s that crossover is 8192/400 ~= 20s, so 30s sits just past
     * it. Re-measure if capacity or typical frame rates change.
     */
    private val decoderTrimJob =
        scope.launch {
            while (true) {
                isActiveFlow.first { it }
                delay(DECODER_AGE_OUT_MS)
                decoder.ageOutCache()
            }
        }

    companion object {
        private const val KEEP_ALIVE_INTERVAL_MS = 60_000L
        private const val DECODER_AGE_OUT_MS = 30_000L
        private const val RELAY_SET_COALESCE_MS = 300L

        /** Silence that ends a burst of [reconnect] calls, and the longest a burst can hold them back. */
        private const val RECONNECT_QUIET_MS = 200L
        private const val RECONNECT_MAX_WAIT_MS = 1_000L
    }

    override fun reconnect(
        onlyIfChanged: Boolean,
        ignoreRetryDelays: Boolean,
    ) {
        val request = Reconnect(onlyIfChanged, ignoreRetryDelays)
        pendingReconnect.update { PendingReconnect(it?.merged?.mergedWith(request) ?: request, request) }
        // Only a trigger for the debounce: what runs is the merged pendingReconnect.
        refreshConnection.tryEmit(request)
    }

    override fun resetBackoff() {
        // Applied eagerly rather than through refreshConnection: that flow debounces,
        // so a reconnect emitted within 200ms would replace this one and lose the reset.
        relayPool.resetBackoff()
    }

    override fun resetBackoff(url: NormalizedRelayUrl) {
        relayPool.getRelay(url)?.resetBackoff()
    }

    override fun ensureInPool(url: NormalizedRelayUrl) {
        // Membership only. Connecting is reconnect()'s job, and going through the pool's
        // own create keeps the relay client identical to the one publish would have made.
        relayPool.createRelayIfAbsent(url)
    }

    override fun keepConnected(url: NormalizedRelayUrl) {
        keptRelays.update { it + (url to (it[url] ?: 0) + 1) }
        // Joining the pool (published, so availableRelaysFlow lists it) does not dial; the
        // reconnect does, as it does for a new subscription.
        relayPool.addRelay(url)
        if (isActive()) reconnect(onlyIfChanged = true)
    }

    override fun releaseConnection(url: NormalizedRelayUrl) {
        // The next relay-set update drops the relay if nothing else wants it.
        keptRelays.update { kept ->
            val holds = kept[url] ?: return@update kept
            if (holds <= 1) kept - url else kept + (url to holds - 1)
        }
    }

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) {
        val asked = filters
        val filters = asked.withoutUnmatchable()
        val relaysToUpdate = activeRequests.addOrUpdate(subId, filters, listener)

        if (isActive()) {
            joinPool(filters)
            activeRequests.sendToRelayIfChanged(subId, relaysToUpdate) { relay, cmd ->
                if (cmd is CloseCmd || cmd is AuthCmd) {
                    relayPool.sendIfConnected(relay, cmd)
                } else {
                    relayPool.sendOrConnectAndSync(relay, cmd)
                }
            }

            // wakes up all the other relays
            // makes sure the relay wakes up if it was disconnected by the server
            // upon connection, the relay will run the default Sync and update all
            // filters, including this one.
            reconnect(true)
        }

        // A relay asked only for what can't exist has its whole answer now: nothing stored, so a
        // caller waiting on its EOSE isn't left waiting for a REQ that never went.
        if (listener != null && filters !== asked) {
            asked.forEach { (relay, unmatchable) ->
                if (relay !in filters) listener.onEose(relay, unmatchable)
            }
        }
    }

    /**
     * Adds every relay [filters] asks something of to the pool in one membership change. The send
     * below would add each on its own, and every addition republishes the whole membership: a
     * subscription over a few thousand relays spent most of its call copying it.
     */
    private fun joinPool(filters: Map<NormalizedRelayUrl, List<Filter>>) {
        if (filters.size < 2) return
        relayPool.addAllRelays(filters.mapNotNull { (relay, asks) -> relay.takeIf { asks.isNotEmpty() } })
    }

    override fun count(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
    ) {
        val filters = filters.withoutUnmatchable()
        val relaysToUpdate = activeCounts.addOrUpdate(subId, filters)

        if (isActive()) {
            joinPool(filters)
            activeCounts.sendToRelayIfChanged(subId, relaysToUpdate) { relay, cmd ->
                if (cmd is CloseCmd || cmd is AuthCmd) {
                    relayPool.sendIfConnected(relay, cmd)
                } else {
                    relayPool.sendOrConnectAndSync(relay, cmd)
                }
            }

            // wakes up all the other relays
            reconnect(true)
        }
    }

    override fun publish(
        event: Event,
        relayList: Set<NormalizedRelayUrl>,
    ) = publish(event, relayList, null)

    override fun publishRaw(
        event: Event,
        eventJson: String,
        relayList: Set<NormalizedRelayUrl>,
    ) = publish(event, relayList, eventJson)

    private fun publish(
        event: Event,
        relayList: Set<NormalizedRelayUrl>,
        eventJson: String?,
    ) {
        val relaysToUpdate = eventOutbox.markAsSending(event, relayList, eventJson)

        if (isActive()) {
            eventOutbox.sendToRelayIfChanged(event, relaysToUpdate) { relay, cmd ->
                relayPool.sendOrConnectAndSync(relay, cmd)
            }

            // wakes up all the other relays
            reconnect(true)
        }
    }

    override fun unsubscribe(subId: String) {
        val relaysToUpdateReqs = activeRequests.remove(subId)
        val relaysToUpdateCounts = activeCounts.remove(subId)

        // The flush must run even while INACTIVE, because it is also what releases the
        // subscription's state row. The app backgrounds constantly and tears feeds down
        // while it is down there; gating this on isActive() would leak a row per teardown
        // for the whole background stretch, and every one of them would then be scanned
        // on every relay connect once the app comes back.
        //
        // What is gated is the wire traffic: while inactive the pool is disconnected, so
        // sending is both impossible and pointless (the relay dropped the subscription
        // when the socket died) -- and routing through the pool would materialize a relay
        // client for a relay we deliberately stopped talking to.
        val send: (NormalizedRelayUrl, Command) -> Unit =
            if (isActive()) relayPool::sendIfConnected else { _, _ -> }

        activeRequests.sendToRelayIfChanged(subId, relaysToUpdateReqs, send)
        activeCounts.sendToRelayIfChanged(subId, relaysToUpdateCounts, send)
    }

    override fun syncFilters(relay: IRelayClient) {
        if (isActive()) {
            // Inline, not launched. On a fresh connection this runs from the socket's onOpen,
            // while the relay client holds every other send until it returns, so whatever was
            // registered while the socket was opening goes out ahead of what is sent once it is
            // up. Launched, the replay raced those sends: a REQ registered before the connection
            // opened could reach the relay after an EVENT sent right after it did, and kind 24133
            // is ephemeral, so a NIP-46 request sent that way reached no bunker (measured in
            // NostrSignerRemotePrivateZapTest on a loaded iOS simulator: the wire carried
            // [REQ remote, EVENT] and only then the bunker's REQ).
            //
            // A back-off a relay stated outlives the socket it was stated on: a reconnect
            // replays everything, so the replay goes through the same gate.
            activeRequests.syncState(relay.url, relay::sendFromSync)
            activeCounts.syncState(relay.url, relay::sendFromSync)
            eventOutbox.syncState(relay.url, relay::sendFromSync)
        }
    }

    override fun syncAfterAuth(relay: IRelayClient) {
        if (isActive()) {
            activeRequests.syncAfterAuth(relay.url, relay::sendFromSync)
            activeCounts.syncAfterAuth(relay.url, relay::sendFromSync)
            eventOutbox.syncAfterAuth(relay.url, relay::sendFromSync)
        }
    }

    /**
     * when a new connection starts, resets the state
     */
    override fun onConnecting(relay: IRelayClient) {
        activeRequests.onConnecting(relay.url)
        forEachListener { it.onConnecting(relay) }
    }

    /**
     * Relay just connected. Use this to send all
     * filters and events you need.
     */
    override fun onConnected(
        relay: IRelayClient,
        pingMillis: Int,
        compressed: Boolean,
    ) {
        syncFilters(relay)
        forEachListener { it.onConnected(relay, pingMillis, compressed) }
    }

    override fun onSent(
        relay: IRelayClient,
        cmdStr: String,
        cmd: Command,
        success: Boolean,
    ) {
        if (success) {
            activeRequests.onSent(relay.url, cmd)
            activeCounts.onSent(relay.url, cmd)
            eventOutbox.onSent(relay.url, cmd)?.let { gaveUp ->
                forEachListener { it.onEventGaveUp(relay, gaveUp) }
            }
        }
        forEachListener { it.onSent(relay, cmdStr, cmd, success) }
    }

    // Per relay message, so the common case allocates nothing of its own: an EVENT with no
    // connection listener only concerns the subscriptions (counts, the outbox and the CLOSED/OK
    // handling below ignore it), and a suspend function whose only suspend call is a tail call
    // gets no continuation. Everything else takes the full path.
    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) = if (msg is EventMessage && listeners.value.forMessages.isEmpty()) {
        activeRequests.onIncomingMessage(relay, msg)
    } else {
        onIncomingMessageInFull(relay, msgStr, msg)
    }

    private suspend fun onIncomingMessageInFull(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        activeRequests.onIncomingMessage(relay, msg)
        activeCounts.onIncomingMessage(relay, msg)
        // Only an OK concerns the outbox: don't build the auth lambda for every EVENT.
        if (msg is OkMessage) eventOutbox.onIncomingMessage(relay.url, msg) { authMayLand(relay.url) }

        // NIP-01: a `rate-limited:` refusal may say how long to back off. Hand the refused REQ
        // or EVENT straight back to the relay, whose [RateLimitGate] holds it until the back-off
        // passes; without one, it stays parked as before. COUNTs are one-shot and not re-sent.
        when (msg) {
            is ClosedMessage -> {
                val backOff = msg.retryAfterMs
                if (backOff != null && RateLimitGate.honors(backOff) && activeCounts.getSubscriptionFiltersOrNull(msg.subId) == null) {
                    activeRequests.retryRateLimited(relay.url, setOf(msg.subId), relay::sendOrConnectAndSync)
                }
            }

            is OkMessage -> {
                val backOff = msg.retryAfterMs
                if (!msg.success && backOff != null && RateLimitGate.honors(backOff)) {
                    eventOutbox.retryRateLimited(relay.url, setOf(msg.eventId), relay::sendOrConnectAndSync)
                }
            }

            else -> {}
        }

        forEachMessageListener { it.onIncomingMessage(relay, msgStr, msg) }
    }

    /**
     * Relay just diconnected.
     */
    override fun onDisconnected(relay: IRelayClient) {
        // A relay dropped from the pool and wanted again at once gets a new client, and the old
        // one's end can be reported after that one connected: it says nothing about the REQs
        // that are open on the new connection.
        val current = relayPool.getRelay(relay.url)
        if (current == null || current === relay) activeRequests.onDisconnected(relay.url)
        forEachListener { it.onDisconnected(relay) }

        // If the client is still active and the relay is still in the
        // desired set (i.e. there are subscriptions, counts or pending
        // outbox events that want it), reconnect it. Without this, a
        // server-initiated close leaves the relay disconnected until a
        // subscription change or an explicit reconnect() arrives.
        // The reconnect path is debounced and goes through
        // reconnectIfNeedsTo, which respects each relay's exponential
        // backoff so we don't hammer dead relays.
        // Live, not allRelays.value: that lags up to 300ms behind, and a relay that drops within
        // that window of joining would not be in it yet.
        if (isActive() && isWanted(relay.url)) {
            reconnect(onlyIfChanged = true)
            retryWhenBackoffEnds(relay)
        }
    }

    /** One pending retry per relay; a newer disconnect replaces the older timer. */
    private val backoffRetries = LargeCache<NormalizedRelayUrl, Job>()

    /**
     * The reconnect above is gated by the relay's backoff: a relay that dropped soon after its
     * last dial (1s, doubling) is skipped, and nothing asked again until the keep-alive sweep,
     * up to a minute later. A subscription's REQ or a publish's EVENT waited that long. Ask
     * again exactly when the backoff ends, as long as the client is active and still wants
     * the relay (offline, the host calls [disconnect], so no retry storms a dead network).
     */
    private fun retryWhenBackoffEnds(relay: IRelayClient) {
        val waitSeconds = relay.secondsUntilReconnect() ?: return
        if (waitSeconds <= 0) return
        backoffRetries.get(relay.url)?.cancel()
        backoffRetries.put(
            relay.url,
            scope.launch {
                delay(waitSeconds * 1000)
                backoffRetries.remove(relay.url)
                if (isActive() && isWanted(relay.url)) reconnect(onlyIfChanged = true)
            },
        )
    }

    override fun onCannotConnect(
        relay: IRelayClient,
        errorMessage: String,
    ) {
        activeRequests.onCannotConnect(relay.url, errorMessage)
        activeCounts.onCannotConnect(relay.url, errorMessage)
        // Kept pending to be re-sent on reconnect; only what this failure gave up on is reported.
        eventOutbox.onCannotConnect(relay.url).forEach { gaveUp -> forEachListener { it.onEventGaveUp(relay, gaveUp) } }

        forEachListener { it.onCannotConnect(relay, errorMessage) }
    }

    override fun getOrCreateRelay(url: NormalizedRelayUrl): IRelayClient = relayPool.getOrCreateRelay(url)

    /**
     * Whether an AUTH for [relay] can still land, so that its `auth-required:` refusal means
     * "later": someone answers challenges, and this relay's last AUTH did not fail.
     */
    private fun authMayLand(relay: NormalizedRelayUrl): Boolean = authResponders.value.any { it.authSnapshot(relay).phase != RelayAuthSnapshot.Phase.AUTH_FAILED }

    override fun authResponders(): Set<IAuthStatus> = authResponders.value

    override fun addAuthResponder(responder: IAuthStatus) {
        authResponders.update { it + responder }
    }

    override fun removeAuthResponder(responder: IAuthStatus) {
        authResponders.update { it - responder }
    }

    override fun addConnectionListener(listener: RelayConnectionListener) {
        listeners.update { it.plus(listener) }
    }

    fun hasConnectionListener(listener: RelayConnectionListener): Boolean = listener in listeners.value.all

    override fun removeConnectionListener(listener: RelayConnectionListener) {
        listeners.update { it.minus(listener) }
    }

    override fun activeRequests(url: NormalizedRelayUrl): Map<String, List<Filter>> = activeRequests.activeFiltersFor(url)

    override fun activeCounts(url: NormalizedRelayUrl): Map<String, List<Filter>> = activeCounts.activeFiltersFor(url)

    override fun disallowedKinds(url: NormalizedRelayUrl): Set<Int> = activeRequests.relayRefusals.disallowedKinds(url)

    override fun maxFilters(url: NormalizedRelayUrl): Int? = activeRequests.relayRefusals.maxFilters(url)

    override fun applyRelayLimits(
        url: NormalizedRelayUrl,
        maxFilters: Int?,
        maxSubscriptions: Int?,
    ) = activeRequests.onRelayLimits(url, maxFilters, maxSubscriptions) { cmd ->
        if (cmd is CloseCmd) relayPool.sendIfConnected(url, cmd) else relayPool.sendOrConnectAndSync(url, cmd)
    }

    override fun registrySizes() =
        RegistrySizes(
            liveRequests = activeRequests.activeSubscriptionCount(),
            liveCounts = activeCounts.activeQueryCount(),
        )

    override fun activeOutboxCache(url: NormalizedRelayUrl): Set<HexKey> = eventOutbox.activeOutboxCacheFor(url)

    override fun activeOutboxEvents(url: NormalizedRelayUrl): List<Event> = eventOutbox.activeOutboxEventsFor(url)

    override fun pendingPublishRelaysFor(eventId: HexKey): Set<NormalizedRelayUrl>? = eventOutbox.pendingRelaysFor(eventId)

    override fun getReqFiltersOrNull(subId: String): Map<NormalizedRelayUrl, List<Filter>>? = activeRequests.getSubscriptionFiltersOrNull(subId)

    override fun getCountFiltersOrNull(subId: String): Map<NormalizedRelayUrl, List<Filter>>? = activeCounts.getSubscriptionFiltersOrNull(subId)

    override fun connectedRelaysFlow() = relayPool.connectedRelays

    override fun availableRelaysFlow() = relayPool.availableRelays

    override fun close() {
        disconnect()
        listeners.value = ConnectionListeners.NONE
        activeCounts.destroy()
        activeRequests.destroy()
        eventOutbox.destroy()
        scope.cancel()
    }
}

/**
 * The client's connection listeners, swapped whole: [all] of them, and the ones that read relay
 * messages, [forMessages], kept apart so the per-message path skips the others.
 */
private class ConnectionListeners(
    val all: Array<RelayConnectionListener>,
    val forMessages: Array<RelayConnectionListener>,
) {
    fun plus(listener: RelayConnectionListener): ConnectionListeners =
        if (listener in all) {
            this
        } else {
            ConnectionListeners(
                all + listener,
                if (listener is IgnoresRelayMessages) forMessages else forMessages + listener,
            )
        }

    fun minus(listener: RelayConnectionListener): ConnectionListeners =
        if (listener !in all) {
            this
        } else {
            ConnectionListeners(
                all.filter { it != listener }.toTypedArray(),
                forMessages.filter { it != listener }.toTypedArray(),
            )
        }

    companion object {
        val NONE = ConnectionListeners(emptyArray(), emptyArray())
    }
}

/**
 * Marks a connection listener whose [RelayConnectionListener.onIncomingMessage] is the default
 * no-op: the client then leaves it out of the per-message dispatch.
 */
internal interface IgnoresRelayMessages
