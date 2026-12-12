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
package com.vitorpamplona.quartz.nip01Core.relay.client.pool

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.cache.LargeCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

class PoolEventOutbox {
    /**
     * Pending publishes, keyed by event id.
     *
     * A concurrent map, NOT a copy-on-write immutable one. It used to be
     * `@Volatile var eventOutbox = mapOf(...)` reassigned with
     * `eventOutbox + Pair(...)`, which copies EVERY entry on EVERY publish —
     * so publishing N events cost O(N^2). Measured on a bulk push with ~970k
     * entries resident: 22.7ms per event, of which ~20.5ms was this map, and
     * the rate decayed as the outbox grew (45.6 -> 44.6 -> 43.2 ev/s across
     * three windows). The store fetch behind the same loop cost 1.2ms.
     *
     * [LargeCache] is a ConcurrentSkipListMap on JVM/Android (ordered, for the range
     * scans other caches need; a striped hash map on native), so put/get/remove are
     * O(log n), not O(n), and cross-thread visibility no longer needs the volatile
     * republish.
     */
    private val eventOutbox = LargeCache<HexKey, PoolEventOutboxState>()
    val relays = MutableStateFlow(setOf<NormalizedRelayUrl>())

    /**
     * Removals since the relay set was last rebuilt.
     *
     * Deciding whether a relay may leave [relays] means asking whether ANY
     * remaining entry still wants it — O(outbox), and doing that per publish
     * is the second half of the quadratic. Additions stay exact and cheap (a
     * union of the event's own relays); removals are swept in batches, because
     * keeping a relay in the set slightly too long only means holding a
     * connection a little longer, while scanning a million entries to retire
     * it promptly costs the whole push.
     */
    @Volatile
    private var pendingSweep = 0

    companion object {
        /** Removals between full relay-set rebuilds — see [pendingSweep]. */
        private const val SWEEP_EVERY = 256
    }

    /** Every relay some pending event is still owed: what [relays] should be. One pass over the outbox. */
    private fun wantedRelays(): Set<NormalizedRelayUrl> {
        val wanted = HashSet<NormalizedRelayUrl>()
        eventOutbox.forEach { _, outboxState -> outboxState.addRemainingTo(wanted) }
        return wanted
    }

    fun needsToUpdateRelays(): Boolean = wantedRelays() != relays.value

    /**
     * Rebuilds [relays] from the outbox in one pass. It used to walk the outbox once per relay in
     * the set, twice over (to decide, then to update): relays x outbox per sweep.
     */
    fun updateRelays() {
        val wanted = wantedRelays()
        relays.update { current -> if (current == wanted) current else wanted }
    }

    fun activeOutboxCacheFor(url: NormalizedRelayUrl): Set<HexKey> {
        val myEvents = mutableSetOf<HexKey>()
        eventOutbox.forEach { eventId, outboxCache ->
            if (outboxCache.isSupposedToGo(url)) {
                myEvents.add(eventId)
            }
        }
        return myEvents
    }

    /**
     * The events still pending delivery to [url]. Unlike [activeOutboxCacheFor] (ids only), this
     * returns the full events so callers can inspect kind/tags — e.g. to explain *why* a relay is
     * being authenticated with (a pending gift wrap => sending a DM to its recipient).
     */
    fun activeOutboxEventsFor(url: NormalizedRelayUrl): List<Event> {
        val myEvents = mutableListOf<Event>()
        eventOutbox.forEach { _, outboxCache ->
            if (outboxCache.isSupposedToGo(url)) {
                myEvents.add(outboxCache.event)
            }
        }
        return myEvents
    }

    /**
     * Returns the relays that have NOT yet acknowledged [eventId] with an OK, or
     * null if the event is not currently tracked (never sent or already fully done).
     * Callers can poll this after publish to detect when relays ack: the set shrinks
     * as OKs arrive, then the entry is removed from the outbox (returns null).
     */
    fun pendingRelaysFor(eventId: HexKey): Set<NormalizedRelayUrl>? = eventOutbox.get(eventId)?.relaysLeft()

    fun markAsSending(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        eventJson: String? = null,
    ): Set<NormalizedRelayUrl> {
        val currentOutbox = eventOutbox.get(event.id)
        if (currentOutbox == null) {
            eventOutbox.put(event.id, PoolEventOutboxState(event, relays, eventJson))
        } else {
            // A union: publishing an event again to some relays (a retry after an AUTH, say)
            // must not drop the relays an earlier publish still waits on. Replacing the set did,
            // and their answer, when it came, no longer counted.
            currentOutbox.addRelays(relays)
            if (eventJson != null) currentOutbox.eventJson = eventJson
        }
        // Additions only, and only what is genuinely new: the union is over
        // this event's relays, never over the whole outbox.
        addRelays(relays)
        // Sent to the relays asked for now, not to every relay still owed it: each send spends a
        // try of that relay's retry budget.
        return relays
    }

    /** Union [wanted] into [relays], touching the flow only when it actually changes. */
    private fun addRelays(wanted: Set<NormalizedRelayUrl>) {
        val missing = wanted - relays.value
        if (missing.isNotEmpty()) relays.update { it + missing }
    }

    /**
     * An entry left the outbox. Retiring its relays needs a full scan, so that
     * is amortised across [SWEEP_EVERY] removals — and always run once the
     * outbox empties, which is the case that must not linger.
     */
    private fun onRemoved() {
        pendingSweep++
        if (pendingSweep >= SWEEP_EVERY || eventOutbox.isEmpty()) {
            pendingSweep = 0
            updateRelays()
        }
    }

    /** Records a send attempt. Returns the event if this attempt exhausted its retry budget for
     *  [url] (i.e. we gave up delivering it there), or null otherwise. */
    fun newTry(
        id: HexKey,
        url: NormalizedRelayUrl,
    ): Event? {
        val waiting = eventOutbox.get(id) ?: return null
        val gaveUp = waiting.newTry(url)
        if (waiting.isDone()) {
            eventOutbox.remove(waiting.event.id)
            onRemoved()
        }
        return if (gaveUp) waiting.event else null
    }

    fun newResponse(
        id: HexKey,
        url: NormalizedRelayUrl,
        success: Boolean,
        message: String,
        retryAfterMs: Long? = null,
        authMayLand: () -> Boolean = { true },
    ) {
        val waiting = eventOutbox.get(id)
        if (waiting != null) {
            waiting.newResponse(url, success, message, retryAfterMs, authMayLand)
            if (waiting.isDone()) {
                eventOutbox.remove(waiting.event.id)
                onRemoved()
            }
        }
    }

    // --------------------------
    // State management functions
    // --------------------------

    /**
     * Re-sends what [relay] is owed. It runs on a connection that is open (on connect, and again
     * once an AUTH lands), so the relay is reachable and each event's run of failed connections to
     * it is over ([PoolEventOutboxState.reachable]).
     */
    fun syncState(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        eventOutbox.forEach { _, outboxCache ->
            if (outboxCache.reachable(relay)) {
                sync(outboxCache.command())
            }
        }
    }

    /**
     * The re-send an accepted AUTH is owed on [relay]: the events it answered `auth-required:`.
     * [syncState] re-sent every pending event, each send spending one of its tries, including
     * events still in flight that the relay was about to answer.
     */
    fun syncAfterAuth(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        eventOutbox.forEach { _, outboxCache ->
            if (outboxCache.isWaitingForAuth(relay)) {
                sync(outboxCache.command())
            }
        }
    }

    /** [authMayLand] is asked only for an `auth-required:`; see [PoolEventOutboxState.newResponse]. */
    fun onIncomingMessage(
        relay: NormalizedRelayUrl,
        msg: Message,
        authMayLand: () -> Boolean = { true },
    ) {
        if (msg is OkMessage) {
            newResponse(msg.eventId, relay, msg.success, msg.message, msg.retryAfterMs, authMayLand)
        }
    }

    /**
     * Re-sends the events of [eventIds] that [relay] refused as `rate-limited:` with a back-off.
     * Sent right after the refusal: the relay's rate-limit gate holds them until the back-off
     * passes. Events already delivered, given up on, or no longer
     * meant for [relay] are skipped. Returns whether any EVENT went out.
     */
    fun retryRateLimited(
        relay: NormalizedRelayUrl,
        eventIds: Set<HexKey>,
        sync: (Command) -> Unit,
    ): Boolean {
        var sent = false
        eventIds.forEach { id ->
            val waiting = eventOutbox.get(id) ?: return@forEach
            waiting.forEachUnsentEvent(relay) {
                sync(waiting.command())
                sent = true
            }
        }
        return sent
    }

    /** Returns the event if this send attempt made us give up delivering it to [relay]. */
    fun onSent(
        relay: NormalizedRelayUrl,
        cmd: Command,
    ): Event? = if (cmd is EventCmd) newTry(cmd.event.id, relay) else null

    fun sendToRelayIfChanged(
        event: Event,
        relaysToUpdate: Set<NormalizedRelayUrl>,
        sync: (NormalizedRelayUrl, Command) -> Unit,
    ) {
        if (relaysToUpdate.isEmpty()) return
        val cmd = eventOutbox.get(event.id)?.command() ?: EventCmd(event)
        relaysToUpdate.forEach { relay ->
            sync(relay, cmd)
        }
    }

    /**
     * A connection to [relay] failed. Every event owed to it stays pending, to be re-sent when it
     * connects again ([PoolEventOutboxState.cannotConnect]); returns the events given up on at
     * [relay] because it has been unreachable too long, which the client reports as gave-ups.
     *
     * When that leaves [relay] owed nothing, it leaves [relays] now rather than at the next sweep:
     * a relay stays in the pool, and is redialled, for as long as it is in that set, and this one
     * just proved it cannot be reached. The walk already saw every entry, so that costs nothing.
     */
    fun onCannotConnect(
        relay: NormalizedRelayUrl,
        now: Long = TimeUtils.now(),
    ): List<Event> {
        var gaveUp: MutableList<PoolEventOutboxState>? = null
        var stillOwed = false
        eventOutbox.forEach { _, outboxCache ->
            when (outboxCache.cannotConnect(relay, now)) {
                PoolEventOutboxState.ConnectFailure.GAVE_UP -> {
                    (gaveUp ?: ArrayList<PoolEventOutboxState>().also { gaveUp = it }).add(outboxCache)
                }

                PoolEventOutboxState.ConnectFailure.KEPT -> {
                    stillOwed = true
                }

                PoolEventOutboxState.ConnectFailure.NOT_OWED -> {}
            }
        }
        val given = gaveUp ?: return emptyList()
        given.forEach { waiting ->
            if (waiting.isDone()) {
                eventOutbox.remove(waiting.event.id)
                onRemoved()
            }
        }
        // Re-checked inside the update, as the sweep does, for a publish to [relay] that landed
        // after the walk passed it.
        if (!stillOwed) {
            relays.update { current ->
                if (relay in current && eventOutbox.values().none { it.isSupposedToGo(relay) }) current - relay else current
            }
        }
        return given.map { it.event }
    }

    fun destroy() {
        eventOutbox.clear()
        pendingSweep = 0
        relays.tryEmit(emptySet())
    }
}
