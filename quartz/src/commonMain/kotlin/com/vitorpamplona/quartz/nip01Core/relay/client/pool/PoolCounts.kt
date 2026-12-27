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

import com.vitorpamplona.quartz.nip01Core.relay.client.counts.CountQueryState
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CountMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.cache.LargeCache
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import kotlinx.coroutines.flow.MutableStateFlow

class PoolCounts {
    private var queries = LargeCache<String, Map<NormalizedRelayUrl, List<Filter>>>()
    val relays = MutableStateFlow(setOf<NormalizedRelayUrl>())

    /** Serializes [updateRelaysOf]' read-compute-emit, as in [PoolRequests]: the last emit has seen every change. */
    private val relaysLock = PlatformLock()

    /** Per query, the relays it is counted under in [relayRefs]. Under [relaysLock]. */
    private val relaysByQuery = HashMap<String, Set<NormalizedRelayUrl>>()

    /** Per relay, how many queries ask it; its keys are [relays]. Under [relaysLock]. */
    private val relayRefs = HashMap<NormalizedRelayUrl, Int>()

    /**
     * **Invariant: LIVE queries only** -- a row exists only while [queries] still wants
     * the id. [onConnecting] and [onDisconnected] scan this whole map on every relay
     * lifecycle event, so a registry that accumulated dead ids would make each connect
     * O(all queries ever made). See the matching note in [PoolRequests].
     */
    private val relayState = LargeCache<String, CountQueryState<NormalizedRelayUrl>>()

    private fun subState(subId: String): CountQueryState<NormalizedRelayUrl> = relayState.getOrCreate(subId) { CountQueryState() }

    /**
     * State row for a query that is still desired, creating it on first use. Returns
     * null once the query is removed, so a frame still on the wire (or a CLOSE ack for
     * a REQ id, which NostrClient also routes through this registry) can never
     * resurrect a dead row.
     */
    private fun liveState(queryId: String): CountQueryState<NormalizedRelayUrl>? = if (queries.containsKey(queryId)) subState(queryId) else null

    /** Live query count. Exposed so a host can alarm on registry growth. */
    fun activeQueryCount(): Int = relayState.size()

    /**
     * Moves only [queryId]'s own relays' counts, so a COUNT costs its relays and not a rescan of
     * every live query. Reads the query under the lock: whichever call runs last has seen its
     * latest change.
     */
    private fun updateRelaysOf(queryId: String) {
        relaysLock.lock()
        try {
            val now = queries.get(queryId)?.keys?.toSet() ?: emptySet()
            val before = relaysByQuery[queryId] ?: emptySet()
            if (now == before) return
            var changed = false
            before.forEach { relay ->
                if (relay !in now) {
                    val left = (relayRefs[relay] ?: 1) - 1
                    if (left <= 0) {
                        relayRefs.remove(relay)
                        changed = true
                    } else {
                        relayRefs[relay] = left
                    }
                }
            }
            now.forEach { relay ->
                if (relay !in before) {
                    val refs = relayRefs[relay] ?: 0
                    relayRefs[relay] = refs + 1
                    if (refs == 0) changed = true
                }
            }
            if (now.isEmpty()) relaysByQuery.remove(queryId) else relaysByQuery[queryId] = now
            if (changed) relays.value = relayRefs.keys.toSet()
        } finally {
            relaysLock.unlock()
        }
    }

    fun activeFiltersFor(url: NormalizedRelayUrl): Map<String, List<Filter>> {
        val myRelays = mutableMapOf<String, List<Filter>>()
        queries.forEach { sub, perRelayFilters ->
            val filters = perRelayFilters.get(url)
            if (filters != null) {
                myRelays.put(sub, filters)
            }
        }
        return myRelays
    }

    /**
     * Adds a new query to the pool, and returns the relays that need to be updated.
     */
    fun addOrUpdate(
        subscriptionId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
    ): Set<NormalizedRelayUrl> {
        val oldRelays = queries.get(subscriptionId)?.keys ?: emptySet()
        queries.put(subscriptionId, filters)
        updateRelaysOf(subscriptionId)
        return oldRelays + filters.keys
    }

    /**
     * Removes the query from the pool, and returns the relays that need to be updated.
     */
    fun remove(queryId: String): Set<NormalizedRelayUrl> =
        if (queries.containsKey(queryId)) {
            val oldRelays = queries.get(queryId)?.keys ?: emptySet()
            queries.remove(queryId)
            updateRelaysOf(queryId)
            // The state row survives until [sendToRelayIfChanged] flushes the CLOSE --
            // that decision compares against the filters this relay still has in flight.
            oldRelays
        } else {
            // Not ours (a REQ id, or a double remove): drop any dead row.
            relayState.remove(queryId)
            emptySet()
        }

    fun getSubscriptionFiltersOrNull(queryId: String): Map<NormalizedRelayUrl, List<Filter>>? = queries.get(queryId)

    // --------------------------
    // State management functions
    // --------------------------
    fun onConnecting(url: NormalizedRelayUrl) {
        relayState.forEach { subId, state ->
            state.connecting(url)
        }
    }

    fun syncState(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        queries.forEach { subId, filters ->
            val filters = filters[relay]
            if (!filters.isNullOrEmpty()) {
                // Marked before the frame leaves, so a fast answer is not overwritten by the send report.
                liveState(subId)?.markSending(relay, filters)
                sync(CountCmd(subId, filters))
            }
        }
    }

    /** The COUNTs an accepted AUTH re-sends on [relay]: those it CLOSED, or never got. See [PoolRequests.syncAfterAuth]. */
    fun syncAfterAuth(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        queries.forEach { subId, filters ->
            val filters = filters[relay]
            val state = liveState(subId)
            if (!filters.isNullOrEmpty() && state != null && state.isUnansweredOrRefused(relay)) {
                state.markSending(relay, filters)
                sync(CountCmd(subId, filters))
            }
        }
    }

    fun onSent(
        relay: NormalizedRelayUrl,
        cmd: Command,
    ) {
        when (cmd) {
            is CountCmd -> liveState(cmd.queryId)?.onQuery(relay, cmd.filters)

            // NostrClient routes every CLOSE through both registries, so the vast
            // majority of these ids are REQ subs this class has never heard of.
            is CloseCmd -> liveState(cmd.subId)?.onCloseQuery(relay)
        }
    }

    fun onIncomingMessage(
        relay: IRelayClient,
        msg: Message,
    ) {
        when (msg) {
            is CountMessage -> {
                liveState(msg.queryId)?.onCountReply(relay.url)
                sendToRelayIfChanged(msg.queryId, relay.url) { cmd ->
                    relay.sendOrConnectAndSync(cmd)
                }
            }

            is ClosedMessage -> {
                liveState(msg.subId)?.onClosed(relay.url)
                sendToRelayIfChanged(msg.subId, relay.url) { cmd ->
                    relay.sendOrConnectAndSync(cmd)
                }
            }
        }
    }

    fun onDisconnected(url: NormalizedRelayUrl) {
        relayState.forEach { subId, state ->
            state.disconnected(url)
        }
    }

    fun sendToRelayIfChanged(
        queryId: String,
        relaysToUpdate: Set<NormalizedRelayUrl>,
        sync: (NormalizedRelayUrl, Command) -> Unit,
    ) {
        relaysToUpdate.forEach { relay ->
            // sending multiple COUNTs triggers multiple answers back and we then don't know which
            // one is which: one in flight holds the change until it is answered.
            decide(queryId, relay, skipIfInFlight = true)?.let { cmd ->
                sync(relay, cmd)
                // Asked again while its CLOSE was being written: that count() found the old COUNT
                // still there and sent nothing, or its COUNT went out ahead of the CLOSE.
                if (cmd is CloseCmd) {
                    val again = decide(queryId, relay, skipIfInFlight = false)
                    if (again is CountCmd) sync(relay, again)
                }
            }
        }

        // Query is gone and every relay has been told: drop the row (see [relayState]).
        if (!queries.containsKey(queryId)) {
            relayState.remove(queryId)
            // A concurrent count() may have re-added this id; leave it the empty row it
            // expects rather than a missing one.
            if (queries.containsKey(queryId)) subState(queryId)
        }
    }

    fun sendToRelayIfChanged(
        queryId: String,
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        decide(queryId, relay, skipIfInFlight = false)?.let(sync)
    }

    /** Decides and pre-marks the command for [queryId] on [relay] under its state's lock; see [CountQueryState.decide]. */
    private fun decide(
        queryId: String,
        relay: NormalizedRelayUrl,
        skipIfInFlight: Boolean,
    ): Command? {
        val newFilters = queries.get(queryId)?.get(relay)
        val state = relayState.get(queryId) ?: if (newFilters.isNullOrEmpty()) return null else subState(queryId)
        return state.decide(queryId, relay, newFilters, skipIfInFlight)
    }

    fun sendToRelayIfChanged(
        queryId: String,
        oldFilters: List<Filter>?,
        newFilters: List<Filter>?,
        sync: (Command) -> Unit,
    ) {
        if (newFilters.isNullOrEmpty()) {
            // some relays are not in this sub anymore. Stop their subscriptions
            if (!oldFilters.isNullOrEmpty()) {
                // only update if the old filters are not already closed.
                sync(CloseCmd(queryId))
            }
        } else if (oldFilters.isNullOrEmpty()) {
            // new relays were added. Start a new sub in them
            sync(CountCmd(queryId, newFilters))
        } else if (FiltersChanged.needsToResendRequest(oldFilters, newFilters)) {
            // filters were changed enough (not only an update in since) to warn a new update
            sync(CountCmd(queryId, newFilters))
        } else {
            // They are the same don't do anything.
        }
    }

    /**
     * If cannot connect, closes subs
     */
    fun onCannotConnect(
        relay: NormalizedRelayUrl,
        errorMessage: String,
    ) {
        // mark as impossible to get count from this relay
    }

    fun destroy() {
        relayState.clear()
        relaysLock.lock()
        try {
            queries.clear()
            relaysByQuery.clear()
            relayRefs.clear()
            relays.value = emptySet()
        } finally {
            relaysLock.unlock()
        }
    }
}
