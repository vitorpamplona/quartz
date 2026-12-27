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
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow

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
     * Orders what leaves the outbox against what joins it: an entry's creation, the relays added
     * to it and its removal, together with [owedPerRelay] and [relays]. Unordered, two threads
     * publishing one event each created its entry and the second lost the first's relays, and a
     * publish could add relays to an entry its last OK was just removing: either way the event was
     * no longer re-sent there after a dropped connection. No send or callback runs under it.
     */
    private val lock = PlatformLock()

    /**
     * How many pending events each relay is owed; its keys are what [relays] should be. Under
     * [lock]. Kept as events come and go, so nothing scans the outbox to learn whether a relay is
     * still wanted: a scan could also miss an event published while it ran, and the pool then
     * dropped that event's relay, socket included, before its OK.
     */
    private val owedPerRelay = HashMap<NormalizedRelayUrl, Int>()

    /**
     * Relays still in [relays] that are owed nothing anymore. Under [lock]. Joining [relays] is
     * immediate; leaving waits until a quarter of the set is done with, since each change copies
     * the set: one event's OKs from thousands of relays would each have copied all that are left.
     * Keeping a relay slightly too long only holds its connection a little longer.
     */
    private var doneRelays = 0

    companion object

    fun needsToUpdateRelays(): Boolean = lock.withLock { owedPerRelay.keys != relays.value }

    /** Sets [relays] to every relay some pending event is still owed. Publishes and OKs keep it so already. */
    fun updateRelays() = lock.withLock { publishRelays() }

    /** Under [lock]. */
    private fun publishRelays() {
        doneRelays = 0
        relays.value = owedPerRelay.keys.toSet()
    }

    /**
     * [relay] is no longer owed [waiting]: takes it off [relay]'s count and, once no relay is owed
     * it, out of the outbox (unless a publish has just added one).
     */
    private fun noLongerOwed(
        waiting: PoolEventOutboxState,
        relay: NormalizedRelayUrl,
    ) = lock.withLock {
        val id = waiting.event.id
        if (waiting.isDone() && eventOutbox.get(id) === waiting) eventOutbox.remove(id)
        // Absent only after [destroy].
        val left = (owedPerRelay[relay] ?: return@withLock) - 1
        if (left > 0) {
            owedPerRelay[relay] = left
        } else {
            owedPerRelay.remove(relay)
            doneRelays++
            if (doneRelays * 4 >= relays.value.size) publishRelays()
        }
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
        // Owed to no relay, no OK would ever take it out of the outbox.
        if (relays.isEmpty()) return relays
        lock.withLock {
            val current = eventOutbox.get(event.id)
            val added =
                if (current == null) {
                    eventOutbox.put(event.id, PoolEventOutboxState(event, relays, eventJson))
                    relays
                } else {
                    // A union: publishing an event again to some relays (a retry after an AUTH, say)
                    // must not drop the relays an earlier publish still waits on. Replacing the set did,
                    // and their answer, when it came, no longer counted.
                    if (eventJson != null) current.eventJson = eventJson
                    current.addOwed(relays)
                }
            var newRelay = false
            for (relay in added) {
                val owed = owedPerRelay[relay] ?: 0
                owedPerRelay[relay] = owed + 1
                if (owed == 0) {
                    if (relay in this.relays.value) doneRelays-- else newRelay = true
                }
            }
            if (newRelay) publishRelays()
        }
        // Sent to the relays asked for now, not to every relay still owed it: each send spends a
        // try of that relay's retry budget.
        return relays
    }

    /** Records a send attempt. Returns the event if this attempt exhausted its retry budget for
     *  [url] (i.e. we gave up delivering it there), or null otherwise. */
    fun newTry(
        id: HexKey,
        url: NormalizedRelayUrl,
    ): Event? {
        val waiting = eventOutbox.get(id) ?: return null
        if (!waiting.newTry(url)) return null
        noLongerOwed(waiting, url)
        return waiting.event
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
            if (waiting.answered(url, success, message, retryAfterMs, authMayLand)) noLongerOwed(waiting, url)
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
     * When that leaves [relay] owed nothing, it leaves [relays] at once: a relay stays in the pool,
     * and is redialled, for as long as it is in that set, and this one just proved it cannot be
     * reached.
     */
    fun onCannotConnect(
        relay: NormalizedRelayUrl,
        now: Long = TimeUtils.now(),
    ): List<Event> {
        var gaveUp: MutableList<PoolEventOutboxState>? = null
        eventOutbox.forEach { _, outboxCache ->
            if (outboxCache.cannotConnect(relay, now) == PoolEventOutboxState.ConnectFailure.GAVE_UP) {
                (gaveUp ?: ArrayList<PoolEventOutboxState>().also { gaveUp = it }).add(outboxCache)
            }
        }
        val given = gaveUp ?: return emptyList()
        given.forEach { noLongerOwed(it, relay) }
        lock.withLock { if (relay !in owedPerRelay && relay in relays.value) publishRelays() }
        return given.map { it.event }
    }

    fun destroy() =
        lock.withLock {
            eventOutbox.clear()
            owedPerRelay.clear()
            publishRelays()
        }
}
