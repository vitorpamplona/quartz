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

import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.ReqSubStatus
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.RequestSubscriptionState
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.LimitsMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.cache.LargeCache
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Manages relay subscriptions for the entire pool in a way that only
 * sends new states to the relay if they have changed.
 *
 * This code also awaits a subscription to come to EOSE since many relays
 * have through switching subs while they are processing the past.
 */
class PoolRequests(
    /**
     * How many times a relay may CLOSE the *same* filter (across reconnects) before we
     * stop replaying it to that relay. Small so a structurally-refused REQ (e.g. a
     * search-only relay CLOSING a plain kinds filter) stops fast, but > 1 so a single
     * transient close doesn't silence a legitimate subscription. A meaningful filter
     * change or a successful REQ resets the count.
     */
    private val maxRefusalsBeforeSuppress: Int = 3,
    /**
     * Relay-wide capability refusals (a search-only relay refusing every feed REQ, a
     * write-only relay refusing all REQs). Complements the per-subscription memory: this
     * stops a relay being hammered by many *different* subscriptions it can't serve.
     * Exposed so the app can subtract [RelayReqRefusals.blockedFlow] from feed read-sets.
     */
    val relayRefusals: RelayReqRefusals = RelayReqRefusals(),
) {
    /**
     * Desired subs and listeners
     *
     * These are changed immediately when the local code requests and should map
     * to what the app whants to do.
     */
    private val desiredSubs = LargeCache<String, Map<NormalizedRelayUrl, List<Filter>>>()
    private val desiredSubListeners = ConcurrentMap<String, SubscriptionListener>()
    val desiredRelays = MutableStateFlow(setOf<NormalizedRelayUrl>())

    /**
     * Serializes [updateRelays]' read-compute-emit. Every change lands in [desiredSubs]
     * before its [updateRelays] runs, so whichever call emits last has read every change
     * made before it. Without the lock a snapshot taken before a concurrent change could
     * be emitted after it, and the pool would drop a relay a live subscription needs.
     */
    private val desiredRelaysLock = PlatformLock()

    /** Per sub, the relays it makes wanted (a non-suppressed filter for them). Under [desiredRelaysLock]. */
    private val wantedBySub = HashMap<String, Set<NormalizedRelayUrl>>()

    /** Per relay, how many subs make it wanted; its keys are [desiredRelays]. Under [desiredRelaysLock]. */
    private val relayRefs = HashMap<NormalizedRelayUrl, Int>()

    /**
     * Relay states map what we think the relay is doing
     *
     * This is important to link responses with which filter was a sub replying to and
     * to figure out if we need to update the relay if a REQ has changed.
     *
     * **Invariant: this holds LIVE subscriptions only.** A row exists between
     * [addOrUpdate] and the [sendToRelayIfChanged] that flushes the CLOSE for a
     * [remove]d sub, and nothing else may create one (see [onSent]). That invariant is
     * what bounds [onConnecting] / [onDisconnected] / [onCannotConnect], which scan the
     * whole map on every relay lifecycle event: a registry that instead accumulated
     * every sub id ever used makes each connect O(all subs ever created), and on a
     * server-side pool driving thousands of relays those scans saturate the dispatcher
     * and starve every other plane sharing the client.
     *
     * A hash map, like [desiredSubListeners]: both are looked up on every EVENT, where a sorted
     * map ([LargeCache] on the JVM) compared the id with a dozen others that share its prefix.
     * Off the JVM both are the same striped hash table.
     */
    private val relayState = ConcurrentMap<String, RequestSubscriptionState<NormalizedRelayUrl>>()

    private fun subState(subId: String): RequestSubscriptionState<NormalizedRelayUrl> = relayState.getOrPut(subId) { RequestSubscriptionState() }

    /*
     * Sibling REQs. A relay that caps the filters of one REQ ([RelayReqRefusals.maxFilters]) gets a
     * subscription whose filters do not fit, even merged, as several REQs: the first under the
     * subscription's own id, the rest under sibling ids ([siblingId]) of their own, each with a
     * state row of its own here. Only this class knows them: a sibling's events reach the
     * subscription's listener, its EOSE or CLOSED is held until every part on that relay has ended
     * ([eoseOfEveryPart], [closedOfEveryPart]), and the subscription's CLOSE closes every sibling.
     *
     * The split itself ([reqsOf]) is worked out once per change of the subscription's filters there
     * or of what the relay refuses, and kept per relay ([splits]): a relay with no split costs a
     * subscription nothing, and a change moves as few filters between parts as it can.
     */

    /** Sibling [index] (from 1; the subscription's own id is part 0) of the subscription [parent]. */
    private class Part(
        val parent: String,
        val index: Int,
    )

    /** Per sibling id, its place. Kept until the subscription is gone. */
    private val parts = ConcurrentMap<String, Part>()

    /** Per subscription, the highest sibling index it has been given on any relay, to forget them. */
    private val siblingCount = ConcurrentMap<String, Int>()

    /**
     * A subscription's REQs on one relay as last worked out from [source] under the relay's [cap],
     * [refusedKinds] and [most] REQs per subscription, and the highest sibling index it has had
     * there ([known]), whose REQs may still be on the wire.
     */
    private class Split(
        val source: List<Filter>?,
        val cap: Int?,
        val refusedKinds: Set<Int>,
        val most: Int,
        val reqs: List<List<Filter>>,
        val known: Int,
    )

    /** Per relay, per subscription that went over the relay's cap there, its [Split]. */
    private val splits = ConcurrentMap<NormalizedRelayUrl, ConcurrentMap<String, Split>>()

    /** The highest sibling index [parent] has had on [relay]; 0 when it was never split there. */
    private fun knownSiblings(
        parent: String,
        relay: NormalizedRelayUrl,
    ): Int = splits[relay]?.get(parent)?.known ?: 0

    /**
     * [parent]'s REQs on [relay] ([RelayReqRefusals.narrowIntoReqs]): reused while its filters there
     * and what the relay refuses stay as they are, and otherwise worked out again keeping each
     * filter in the part it was in. Only a subscription that went over the relay's cap is kept.
     */
    private fun reqsOf(
        parent: String,
        relay: NormalizedRelayUrl,
    ): List<List<Filter>> {
        val desired = desiredSubs.get(parent)?.get(relay)
        val cap = relayRefusals.maxFilters(relay)
        val bySub = splits[relay]
        val previous = bySub?.get(parent)
        if (previous == null && (cap == null || desired == null || desired.size <= cap)) {
            // Fits in one REQ: nothing to merge, nothing worth keeping.
            return desired?.let { relayRefusals.narrowIntoReqs(relay, it) } ?: emptyList()
        }
        val refusedKinds = relayRefusals.disallowedKinds(relay)
        val most = relayRefusals.maxReqsPerSubscription(relay)
        if (previous != null && previous.source === desired && previous.cap == cap && previous.refusedKinds === refusedKinds && previous.most == most) {
            return previous.reqs
        }
        val reqs = desired?.let { relayRefusals.narrowIntoReqs(relay, it, previous?.reqs) } ?: emptyList()
        val next = Split(desired, cap, refusedKinds, most, reqs, maxOf(previous?.known ?: 0, reqs.size - 1))
        (bySub ?: splits.getOrPut(relay) { ConcurrentMap() }).merge(parent, next) { old, new ->
            if (old.known > new.known) Split(new.source, new.cap, new.refusedKinds, new.most, new.reqs, old.known) else new
        }
        return reqs
    }

    private fun parentOf(subId: String): String = parts[subId]?.parent ?: subId

    private fun listenerOf(subId: String): SubscriptionListener? = desiredSubListeners.get(subId) ?: parts[subId]?.let { desiredSubListeners.get(it.parent) }

    private fun registerSibling(
        parent: String,
        index: Int,
    ): String {
        val id = siblingId(parent, index)
        if (parts[id] == null) {
            parts[id] = Part(parent, index)
            siblingCount.merge(parent, index) { old, new -> maxOf(old, new) }
        }
        return id
    }

    private fun forgetSiblings(parent: String) {
        splits.forEachEntry { _, bySub -> bySub.remove(parent) }
        val count = siblingCount.remove(parent) ?: return
        for (i in 1..count) {
            val id = siblingId(parent, i)
            parts.remove(id)
            relayState.remove(id)
        }
    }

    /**
     * What [subId] sends [relay], as the relay serves it: kinds it refused stripped and, past its
     * filter cap, the part of the subscription's REQs this id carries. Null when it sends nothing.
     */
    private fun desiredFor(
        subId: String,
        relay: NormalizedRelayUrl,
    ): List<Filter>? {
        val part = parts[subId]
        return when {
            part != null -> reqsOf(part.parent, relay).getOrNull(part.index)
            relayRefusals.maxFilters(relay) == null && splits[relay] == null -> desiredSubs.get(subId)?.get(relay)?.let { relayRefusals.narrow(relay, it) }
            else -> reqsOf(subId, relay).firstOrNull()
        }
    }

    /**
     * The commands that bring [parent]'s sibling REQs on [relay] in line with what it wants: a REQ
     * for each part past the first that is not on the wire yet or changed, a CLOSE for each sibling
     * it no longer needs. Each sibling is decided under its own lock, one at a time, and pre-marked
     * like any REQ ([decideCommandLocked]). Nothing to do, and nothing allocated, for a
     * subscription that fits in one REQ and never had siblings.
     */
    private fun siblingCommands(
        parent: String,
        relay: NormalizedRelayUrl,
    ): List<Command> {
        // A relay with no cap and no split: the subscription has one REQ there.
        if (relayRefusals.maxFilters(relay) == null && splits[relay] == null) return emptyList()
        val wanted = reqsOf(parent, relay).size - 1
        val known = knownSiblings(parent, relay)
        if (wanted <= 0 && known == 0) return emptyList()
        val out = ArrayList<Command>()
        for (i in 1..maxOf(wanted, known)) {
            val state =
                if (i <= wanted) {
                    subState(registerSibling(parent, i))
                } else {
                    relayState.get(siblingId(parent, i)) ?: continue
                }
            val id = siblingId(parent, i)
            state.withLock(relay) { decideCommandLocked(state, id, relay) }?.let { out.add(it) }
        }
        return out
    }

    /** The answer to give [subId]'s listener for an EOSE of one of its parts on [relay]. */
    private class PartsEose(
        val forFilters: List<Filter>?,
    )

    /**
     * The EOSE to report for [subId] on [relay], or null while another part of its subscription
     * there is still loading. A subscription in one REQ reports [forFilters] as it is; one in
     * several reports every part's filters together, once. Each part's state is read under its
     * own lock, after the caller released [subId]'s: the last part to finish sees every other
     * one done, so the EOSE is reported at least once (twice, at worst, when two parts finish
     * at the same moment).
     */
    private fun eoseOfEveryPart(
        subId: String,
        relay: NormalizedRelayUrl,
        forFilters: List<Filter>?,
    ): PartsEose? {
        val parent = parentOf(subId)
        val known = knownSiblings(parent, relay)
        if (known == 0) return PartsEose(forFilters)
        val all = ArrayList<Filter>()
        for (i in 0..known) {
            val id = if (i == 0) parent else siblingId(parent, i)
            if (id == subId) {
                forFilters?.let { all.addAll(it) }
                continue
            }
            val state = relayState.get(id) ?: continue
            val (status, filters) = state.withLock(relay) { state.currentState(relay) to state.lastKnownFilterStates(relay) }
            if (status == ReqSubStatus.SENT || status == ReqSubStatus.QUERYING_PAST) return null
            // A part that sends nothing here, or was CLOSED, adds nothing to wait for.
            if (status == ReqSubStatus.LIVE && filters != null) all.addAll(filters)
        }
        return PartsEose(all)
    }

    /** How a split subscription's parts on one relay ended: whether any [loaded] (LIVE), and with which filters. */
    private class PartsEnd(
        val loaded: List<Filter>?,
    )

    /**
     * Once every part of [parent] on [relay] has ended (LIVE, CLOSED or sending nothing), how they
     * ended: [PartsEnd.loaded] has every LIVE part's filters, or is null when none loaded. Null
     * while a part is still loading, a part just re-sent after its CLOSED included. Each part's
     * state is read under its own lock, one at a time.
     */
    private fun closedOfEveryPart(
        parent: String,
        relay: NormalizedRelayUrl,
        known: Int,
    ): PartsEnd? {
        var loaded: ArrayList<Filter>? = null
        for (i in 0..known) {
            val state = relayState.get(if (i == 0) parent else siblingId(parent, i)) ?: continue
            val (status, filters) = state.withLock(relay) { state.currentState(relay) to state.lastKnownFilterStates(relay) }
            if (status == ReqSubStatus.SENT || status == ReqSubStatus.QUERYING_PAST) return null
            if (status == ReqSubStatus.LIVE) (loaded ?: ArrayList<Filter>().also { loaded = it }).addAll(filters.orEmpty())
        }
        return PartsEnd(loaded)
    }

    /** Live subscription count. Exposed so a host can alarm on registry growth. */
    fun activeSubscriptionCount(): Int = relayState.size()

    /*
     * Locking model: every compound access to a subscription's state machine
     * ([RequestSubscriptionState]) — including the check-then-send decision in
     * [decideCommandLocked] — runs inside the stripe for THAT (subscription, relay)
     * pair ([RequestSubscriptionState.withLock], which takes the relay).
     *
     * A single subscription can span many relays, and each relay's socket-reader
     * thread delivers messages into this class concurrently while the app thread
     * adds/removes subscriptions. Two threads must never both observe "no REQ in
     * flight" and both send a REQ for the same (sub, relay).
     *
     * The lock is striped PER RELAY rather than per subscription: every critical
     * section below touches only one relay's slice of the state, so EVENT frames
     * arriving for the same subId from different relays no longer serialize on each
     * other. With ~191 relays that previously made a single per-sub lock contended
     * ~191 threads deep — the production ANR in
     * `quartz/plans/2026-08-03-poolrequests-lock-contention.md`.
     *
     * Two rules this file must keep:
     *  - Never hold two relays' stripes (or two subscriptions') at once. Every loop
     *    below locks exactly one relay at a time.
     *  - Listener callbacks and socket sends are ALWAYS performed outside the lock —
     *    they re-enter this class through [onSent].
     */

    /**
     * This is called when a sub is added or removed from this class and
     * should update the desired relay list to get the pool to connect
     * to new ones or disconnect to old ones if they are not needed anymore
     */
    private fun updateRelays() {
        // A relay is wanted only if at least one desired filter would actually be sent to it.
        // A relay-wide capability block (NO_READS, or SEARCH_ONLY for a non-search filter)
        // drops it here so the pool disconnects — closing the idle socket rather than keeping
        // it open with every REQ suppressed. This is per-filter/capability, so a search-only
        // relay stays connected as long as some sub carries a search filter for it.
        //
        // The full rebuild, for when what is suppressed changed (a relay newly blocked); a
        // subscribe or unsubscribe updates only its own sub ([updateRelaysOf]).
        desiredRelaysLock.lock()
        try {
            wantedBySub.clear()
            relayRefs.clear()
            desiredSubs.forEach { sub, perRelayFilters ->
                val wanted = wantedRelaysOf(perRelayFilters)
                if (wanted.isNotEmpty()) {
                    wantedBySub[sub] = wanted
                    wanted.forEach { relayRefs[it] = (relayRefs[it] ?: 0) + 1 }
                }
            }
            publishDesiredRelaysLocked()
        } finally {
            desiredRelaysLock.unlock()
        }
    }

    private fun wantedRelaysOf(perRelayFilters: Map<NormalizedRelayUrl, List<Filter>>?): Set<NormalizedRelayUrl> {
        if (perRelayFilters.isNullOrEmpty()) return emptySet()
        val wanted = HashSet<NormalizedRelayUrl>(perRelayFilters.size)
        perRelayFilters.forEach { (relay, filters) ->
            if (!relayRefusals.shouldSuppress(relay, filters)) wanted.add(relay)
        }
        return wanted
    }

    /**
     * [updateRelays] for one sub: moves only its own relays' counts. Reads the sub's filters
     * under the lock, so whichever call runs last has seen the latest change to it. The full
     * rescan this replaces walked every desired sub, under the lock, on every subscribe.
     */
    private fun updateRelaysOf(subId: String) {
        desiredRelaysLock.lock()
        try {
            val now = wantedRelaysOf(desiredSubs.get(subId))
            val before = wantedBySub[subId] ?: emptySet()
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
                    val refs = relayRefs[relay]
                    if (refs == null) {
                        relayRefs[relay] = 1
                        changed = true
                    } else {
                        relayRefs[relay] = refs + 1
                    }
                }
            }
            if (now.isEmpty()) wantedBySub.remove(subId) else wantedBySub[subId] = now
            if (changed) publishDesiredRelaysLocked()
        } finally {
            desiredRelaysLock.unlock()
        }
    }

    /** Under [desiredRelaysLock]. */
    private fun publishDesiredRelaysLocked() {
        if (desiredRelays.value.size != relayRefs.size || !desiredRelays.value.containsAll(relayRefs.keys)) {
            desiredRelays.tryEmit(relayRefs.keys.toSet())
        }
    }

    /**
     * Returns all the active filters for a relay, per subscription
     */
    fun activeFiltersFor(url: NormalizedRelayUrl): Map<String, List<Filter>> {
        val myRelays = mutableMapOf<String, List<Filter>>()
        desiredSubs.forEach { sub, perRelayFilters ->
            val filters = perRelayFilters[url]
            if (filters != null) {
                myRelays[sub] = filters
            }
        }
        return myRelays
    }

    /**
     * Adds a new subscription to the pool, and returns which relays
     * MIGHT need to be updated.
     */
    fun addOrUpdate(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ): Set<NormalizedRelayUrl> {
        // saves old relays
        val oldRelays = desiredSubs.get(subId)?.keys ?: emptySet()
        // update filters
        desiredSubs.put(subId, filters)
        // update listener
        if (listener != null) {
            desiredSubListeners[subId] = listener
        }
        // create sub state
        subState(subId)
        // update relays for pool
        updateRelaysOf(subId)
        // return all affected relays
        return oldRelays + filters.keys
    }

    /**
     * Removes the sub from the pool, and returns which relays
     * MIGHT need to be updated.
     */
    fun remove(subId: String): Set<NormalizedRelayUrl> =
        if (desiredSubs.containsKey(subId)) {
            // saves old relays
            val oldRelays = desiredSubs.get(subId)?.keys ?: emptySet()
            // update filters
            desiredSubs.remove(subId)
            // update listener
            desiredSubListeners.remove(subId)
            // update relays for pool
            updateRelaysOf(subId)
            // NOTE: the state row deliberately survives until [sendToRelayIfChanged]
            // flushes the CLOSE -- that decision reads the filters this relay still
            // believes are in flight. Dropping the row here makes the CLOSE frame
            // disappear (the sub then leaks on the RELAY instead).
            // return all affected relays
            oldRelays
        } else {
            // Nothing desired under this id, so any row left behind is dead: a double
            // unsubscribe, or the same id being removed from the sibling registry
            // (NostrClient.unsubscribe hits both this and PoolCounts).
            relayState.remove(subId)
            emptySet()
        }

    fun getSubscriptionFiltersOrNull(subId: String): Map<NormalizedRelayUrl, List<Filter>>? = desiredSubs.get(subId)

    // --------------------------
    // State management functions
    // --------------------------

    /**
     * When a connecting, updates the state of all subs
     */
    fun onConnecting(url: NormalizedRelayUrl) {
        relayRefusals.onDisconnected(url)
        // Change states to connecting. One sub's lock at a time.
        relayState.forEachEntry { _, state ->
            state.withLock(url) { state.connecting(url) }
        }
    }

    /**
     * When a new command is sent to this relay, updates the state
     */
    fun onSent(
        relay: NormalizedRelayUrl,
        cmd: Command,
    ) {
        when (cmd) {
            is ReqCmd -> {
                // Non-creating on purpose: both send paths ([decideCommandLocked] and
                // [syncState]) pre-mark the row under the lock before the frame leaves,
                // so a row always exists for a REQ we actually sent. A null here means
                // the sub was unsubscribed while the frame was in flight -- recreating
                // the row would resurrect a dead subscription in the registry.
                relayState.get(cmd.subId)?.let { state ->
                    state.withLock(relay) { state.onReqSent(relay, cmd.filters) }
                }
                listenerOf(cmd.subId)?.onSubscriptionStarted(
                    relay = relay.url,
                    forFilters = cmd.filters,
                )
            }

            is CloseCmd -> {
                relayState.get(cmd.subId)?.let { state ->
                    state.withLock(relay) { state.onSubscriptionClosed(relay) }
                }
                listenerOf(cmd.subId)?.onSubscriptionClosed(
                    relay = relay.url,
                )
            }
        }
    }

    /**
     * When a new message is received by the relay, updates the sub
     */
    suspend fun onIncomingMessage(
        relay: IRelayClient,
        msg: Message,
    ) {
        when (msg) {
            is EventMessage -> {
                var isLive = false
                var forFilters: List<Filter>? = null
                relayState.get(msg.subId)?.let { state ->
                    state.withLock(relay.url) {
                        val wasInFlight = state.currentState(relay.url) == ReqSubStatus.SENT
                        state.onNewEvent(relay.url)
                        // The first event of a REQ that replaced no live sub: the relay took it.
                        if (wasInFlight && state.currentState(relay.url) == ReqSubStatus.QUERYING_PAST && !state.mayStillBeRefused(relay.url)) {
                            relayRefusals.onStreaming(relay.url, msg.subId)
                        }
                        isLive = state.isLive(relay.url)
                        forFilters = state.lastKnownFilterStates(relay.url)
                    }
                }
                listenerOf(msg.subId)?.onEvent(
                    event = msg.event,
                    isLive = isLive,
                    relay = relay.url,
                    forFilters = forFilters,
                )
            }

            is EoseMessage -> {
                var forFilters: List<Filter>? = null
                val state = relayState.get(msg.subId)
                // A late EOSE for a sub already gone still answers its REQ.
                if (state == null) relayRefusals.answerOldest(relay.url, msg.subId)
                val cmd =
                    state?.let {
                        state.withLock(relay.url) {
                            // Before deciding the next REQ, which goes on the ledger after this one. An
                            // EOSE that asks for AUTH may have held matches back: it proves no cap.
                            val inFlight = state.currentFilters(relay.url)?.size
                            relayRefusals.answerOldest(relay.url, msg.subId, inFlight.takeUnless { msg.needsAuth() })
                            state.onEose(relay.url)
                            if (msg.needsAuth()) state.onAuthHint(relay.url)
                            forFilters = state.lastKnownFilterStates(relay.url)
                            // Decide (and pre-mark) the resend while still holding the
                            // lock, so a concurrent subscribe/unsubscribe on the app
                            // thread can't also decide to send a REQ for this sub.
                            decideCommandLocked(state, msg.subId, relay.url)
                        }
                    }
                listenerOf(msg.subId)?.let { listener ->
                    eoseOfEveryPart(msg.subId, relay.url, forFilters)?.let {
                        listener.onEose(
                            relay = relay.url,
                            forFilters = it.forFilters,
                            hints = msg.hints,
                        )
                    }
                }

                // send a newer version when done
                if (cmd != null) {
                    answerWith(relay, cmd)
                }
            }

            is NoticeMessage -> {
                // A relay that refuses an over-cap REQ by NOTICE (Buzz: "REQ contains 12 filters,
                // maximum is 10"; strfry: "bad req: arr too big", no cap) never says WHICH sub it
                // dropped, and that sub would wait for an EOSE forever. Once the cap is known, every
                // sub whose last REQ on this relay went over it is treated as closed and re-decided,
                // which now narrows it under the cap. A sub the relay has answered (an EOSE, or an
                // event of a REQ that replaced no live sub) was not refused, and a cap guessed from
                // another REQ must not trim it: it is narrowed at its next change. A CLOSED sub keeps
                // its filters and is sent again narrowed. A notice that names no cap is pinned on the
                // REQs written and not answered, not on what is in flight now ([RelayReqRefusals.learnFromNotice]).
                val cap = relayRefusals.learnFromNotice(relay.url, msg.message) ?: return
                // The subscriptions re-sent under the cap, whose filters past it go out as siblings.
                val resplit = mutableSetOf<String>()
                val resend = mutableListOf<Command>()
                relayState.forEachEntry { subId, state ->
                    val cmd =
                        state.withLock(relay.url) {
                            val sent = state.currentFilters(relay.url)
                            val refusable = state.currentState(relay.url) == ReqSubStatus.CLOSED || state.mayStillBeRefused(relay.url)
                            if (sent != null && sent.size > cap && refusable) {
                                state.onClosed(relay.url)
                                resplit.add(parentOf(subId))
                                decideCommandLocked(state, subId, relay.url)
                            } else {
                                null
                            }
                        }
                    if (cmd != null && cmd !is CloseCmd) resend.add(cmd)
                }
                // Every part is decided (and pre-marked) before any goes out, so a fast relay's
                // EOSE for the first finds the others in flight.
                resplit.forEach { parent -> resend.addAll(siblingCommands(parent, relay.url)) }
                resend.forEach { answerWith(relay, it) }
            }

            is LimitsMessage -> {
                // A relay that states its caps up front (LIMITS, sent on connect and after AUTH)
                // has its REQs split under them before it refuses one.
                if (relayRefusals.onRelayLimits(relay.url, msg.maxFilters, msg.maxSubscriptions)) {
                    resyncUnderCap(relay.url, relay::sendOrConnectAndSync)
                }
            }

            is ClosedMessage -> {
                // Relay-wide capability tracking is independent of any single sub's lock. Run
                // it first so decideCommandLocked below already sees the block and any filter cap
                // it learnt; if it newly blocked the relay, drop it from the desired set so the
                // pool disconnects.
                val kindsRefusedBefore = relayRefusals.disallowedKinds(relay.url).size
                // The CLOSED answers the sub's oldest REQ without an answer, which a CLOSE and the
                // sub's next REQ may have replaced since; a second CLOSED for it finds none.
                val answered = relayRefusals.answerOldest(relay.url, msg.subId)
                val newlyBlocked = relayRefusals.onRefused(relay.url, msg.message, answered)
                // A kind the relay named as refused can leave a sub with nothing to send there:
                // the per-sub relay counts are rebuilt, as for a block.
                val learnedKinds = relayRefusals.disallowedKinds(relay.url).size != kindsRefusedBefore

                // A `rate-limited:` CLOSED that states a back-off is not re-decided here: the
                // client hands the current filters to [retryRateLimited], and the relay's
                // rate-limit gate holds that REQ until the back-off passes.
                val backingOff = msg.retryAfterMs != null
                var forFilters: List<Filter>? = null
                var wasLoading = false
                val cmd =
                    relayState.get(msg.subId)?.let { state ->
                        state.withLock(relay.url) {
                            val before = state.currentState(relay.url)
                            wasLoading = before == ReqSubStatus.SENT || before == ReqSubStatus.QUERYING_PAST
                            state.onClosed(relay.url)
                            forFilters = state.lastKnownFilterStates(relay.url)
                            recordRefusalIfStructural(state, relay.url, msg.message, state.ownFilters(relay.url, forFilters))
                            if (backingOff) null else decideCommandLocked(state, msg.subId, relay.url)
                        }
                    }

                if (newlyBlocked || learnedKinds) updateRelays()

                // A cap the CLOSED taught sends the filters past it as siblings, decided (and
                // pre-marked) before anything goes out.
                val parent = parentOf(msg.subId)
                val siblings = if (backingOff) emptyList() else siblingCommands(parent, relay.url)

                val known = knownSiblings(parent, relay.url)
                listenerOf(msg.subId)?.let { listener ->
                    if (known == 0) {
                        listener.onClosed(message = msg.message, relay = relay.url, forFilters = forFilters, params = msg.params)
                    } else {
                        // One part of a split subscription: the relay did not close the
                        // subscription, only that REQ. Once every part has ended, the subscription
                        // either loaded (its EOSE, if this part was what it waited for) or was
                        // closed on every REQ. A part backing off is sent again after it.
                        val end = if (backingOff) null else closedOfEveryPart(parent, relay.url, known)
                        val loaded = end?.loaded
                        when {
                            end == null -> {}

                            loaded == null -> {
                                listener.onClosed(message = msg.message, relay = relay.url, forFilters = forFilters, params = msg.params)
                            }

                            wasLoading -> {
                                listener.onEose(relay = relay.url, forFilters = loaded, hints = null)
                            }
                        }
                    }
                }

                // send a newer version when done, but don't send a close if just closed
                if (cmd != null && cmd !is CloseCmd) {
                    answerWith(relay, cmd)
                }
                siblings.forEach { answerWith(relay, it) }
            }
        }
    }

    /**
     * Brings every subscription on [relay] in line with a cap the relay stated up front
     * ([RelayReqRefusals.onRelayLimits]): a REQ not on the wire, or LIVE over the cap, goes out
     * again under it, and the filters past it as siblings. One in flight is left for its answer.
     */
    private fun resyncUnderCap(
        relay: NormalizedRelayUrl,
        send: (Command) -> Unit,
    ) {
        desiredSubs.forEach { subId, perRelayFilters ->
            if (perRelayFilters.containsKey(relay)) {
                val state = relayState.get(subId)
                val cmd = state?.withLock(relay) { decideCommandLocked(state, subId, relay) }
                val siblings = siblingCommands(subId, relay)
                cmd?.let { sendAndSettle(relay, it, send) }
                siblings.forEach { sendAndSettle(relay, it, send) }
            }
        }
    }

    /**
     * The limits [relay] states up front, from its NIP-11 document (`limitation.max_filters`,
     * `limitation.max_subscriptions`), which the pool does not fetch itself: REQs are split under
     * the filter cap before the relay refuses one ([RelayReqRefusals.onRelayLimits]). [send] writes
     * what has to go out again now. A LIMITS message the relay sends is applied without this.
     */
    fun onRelayLimits(
        relay: NormalizedRelayUrl,
        maxFilters: Int?,
        maxSubscriptions: Int?,
        send: (Command) -> Unit,
    ) {
        if (relayRefusals.onRelayLimits(relay, maxFilters, maxSubscriptions)) resyncUnderCap(relay, send)
    }

    /**
     * Re-sends the REQs of [subIds] that [relay] CLOSED as `rate-limited:` with a back-off. Sent
     * right after the refusal: the relay's
     * [com.vitorpamplona.quartz.nip01Core.relay.client.single.basic.RateLimitGate] holds them until
     * the back-off passes. A CLOSED sub keeps its filters so it is not re-sent on its
     * own (see [RequestSubscriptionState.onClosed]); this forgets them so the current desired
     * filters go out again. A sub that moved on in the meantime — re-sent after a filter change,
     * a reconnect, or dropped from this relay — is left alone. Returns whether any REQ went out.
     */
    fun retryRateLimited(
        relay: NormalizedRelayUrl,
        subIds: Set<String>,
        sync: (Command) -> Unit,
    ): Boolean {
        var sent = false
        subIds.forEach { subId ->
            val cmd =
                relayState.get(subId)?.let { state ->
                    state.withLock(relay) {
                        if (state.currentState(relay) == ReqSubStatus.CLOSED) {
                            state.onSubscriptionClosed(relay)
                            decideCommandLocked(state, subId, relay)
                        } else {
                            null
                        }
                    }
                }
            if (cmd is ReqCmd) {
                sendAndSettle(relay, cmd, sync)
                sent = true
            }
        }
        return sent
    }

    /**
     * [relay]'s rate-limit gate held [held] instead of sending it. Until it goes, what the relay
     * sends for the sub belongs to the REQ before it: a LIVE sub keeps streaming its old
     * filters, and those events must stay matched to them, and live.
     */
    fun onHeld(
        relay: NormalizedRelayUrl,
        held: ReqCmd,
    ) {
        relayState.get(held.subId)?.let { state ->
            state.withLock(relay) { state.onHeld(relay, held.filters) }
        }
        // Not written: the relay cannot refuse it.
        relayRefusals.onReqHeld(relay, held.subId, held.filters.size)
    }

    /**
     * The REQ to write for [held], a REQ [relay]'s rate-limit gate held through a back-off and is
     * releasing now, or null to write nothing. Relays queue a sub's REQs and serve each in full,
     * so there is only ever one per sub on the wire:
     *  - a newer decision owns the row (a NOTICE narrowing, a resubscribe while this one was
     *    being released): its own REQ follows, so this one is dropped. Not the replay after a
     *    successful AUTH: relays drop REQs sent before AUTH finishes, so that replay is the sub's
     *    real REQ, and while this one is still queued it simply takes its place (same sub id);
     *  - the sub is gone: its CLOSE dropped the held REQ, or closes this one, so nothing goes;
     *  - otherwise the sub's CURRENT filters go out. A change made while it waited found the sub
     *    in flight and was left for its EOSE ([decideCommandLocked]); sent here, it costs no
     *    second REQ, and the EOSE finds nothing left to send.
     *
     * The row is marked in flight with the filters that go out before they do, as every send
     * path here pre-marks: a fast relay answers before [onSent] runs, and whatever it answered
     * while the REQ was held came from the REQ before it.
     */
    fun refreshHeld(
        relay: NormalizedRelayUrl,
        held: ReqCmd,
    ): ReqCmd? {
        val state = relayState.get(held.subId) ?: return null
        val desired = desiredFor(held.subId, relay)
        return state.withLock(relay) {
            // Identity, not equality: the decision that queued this REQ recorded this very list,
            // and a newer one (a NOTICE narrowing, a resubscribe) records a list of its own.
            if (state.currentFilters(relay) !== held.filters) return@withLock null
            val heldFor = state.ownFilters(relay, held.filters) ?: held.filters
            val filters = if (desired.isNullOrEmpty() || !FiltersChanged.needsToResendRequest(heldFor, desired)) held.filters else desired
            state.onWriting(relay, filters)
            relayRefusals.onReqWritten(relay, held.subId, filters.size)
            if (filters === held.filters) held else ReqCmd(held.subId, filters)
        }
    }

    /**
     * When the relay disconnects
     */
    fun onDisconnected(url: NormalizedRelayUrl) {
        relayRefusals.onDisconnected(url)
        relayState.forEachEntry { _, state ->
            state.withLock(url) { state.disconnected(url) }
        }
    }

    fun syncState(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        // Pre-mark the subscription as SENT (recording the filters) *before*
        // the frame leaves, so a response can never race ahead of the record.
        // A fast relay — the in-process transport, or any relay that answers
        // before the sender's post-send onSent callback runs — can deliver the
        // EOSE for this REQ while the state still reads "nothing in flight"
        // (onConnecting cleared it and onSent hasn't recorded it yet). The EOSE
        // handler would then see empty filters, conclude it never sent a REQ,
        // and fire a duplicate — replaying the whole page a second time.
        // Recording under the lock up front closes that window.
        //
        // This is a fresh-connection sync (onConnected → onConnecting always
        // cleared the per-relay state first), so every desired filter is
        // (re)sent: unlike the change-driven path there is no in-flight REQ on
        // this brand-new socket to dedupe against. The one exception is a filter
        // this relay has structurally refused too many times — replaying it on
        // every reconnect is the doomed-REQ loop this guard exists to stop.
        //
        // Each subscription's listener may name the filters to write instead
        // ([SubscriptionListener.filtersForSync]), so a long-lived one resumes from where it got
        // to rather than from where it started. It is shown the filters as this relay is sent them
        // (narrowed), the same ones its EOSE will report. Asked before any lock is taken.
        desiredSubs.forEach { subId, perRelayFilters ->
            val own = if (perRelayFilters.containsKey(relay)) desiredFor(subId, relay) else null
            var cmd: ReqCmd? = null
            if (!own.isNullOrEmpty()) {
                val written = filtersForSync(subId, relay, own)
                val filters = if (written === own) own else relayRefusals.narrow(relay, written)
                val send =
                    subState(subId).let { state ->
                        state.withLock(relay) {
                            if (isStructurallyRefused(state, relay, own)) {
                                false
                            } else {
                                state.onOpenReq(relay, filters, standsFor = own.takeIf { filters !== own })
                                relayRefusals.onReqWritten(relay, subId, filters.size)
                                true
                            }
                        }
                    }
                if (send) cmd = ReqCmd(subId, filters)
            }
            // The filters past the relay's cap, as siblings: each row was reset on connecting.
            // Every part is pre-marked before the first goes out.
            val siblings = siblingCommands(subId, relay)
            cmd?.let { sendAndSettle(relay, it, sync) }
            siblings.forEach { sendAndSettle(relay, it, sync) }
            // Dropped meanwhile: the marking above may have created its row again.
            dropRowIfGone(subId)
        }
    }

    /**
     * The re-send an accepted AUTH is owed on [relay]: only the subscriptions the relay could not
     * yet serve for want of it. Those it CLOSED (an `auth-required:` refusal keeps the sub CLOSED
     * with its filters), those with no REQ on this connection, and LIVE ones whose EOSE carried the
     * NIP-42 `"auth"` hint (the relay held matches back). A REQ in flight or LIVE without the hint
     * is left alone: relays that answer frames in order answered one sent before the AUTH
     * (refused or served) before the AUTH's `OK`, and one sent after it is served authenticated.
     * A relay that answers out of order (khatru) can refuse it after the `OK`; the authenticator
     * then runs this again for it ([com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator]).
     * [syncState] re-sent every desired REQ instead, restarting every LIVE subscription (its whole
     * replay again) on every accepted AUTH.
     */
    fun syncAfterAuth(
        relay: NormalizedRelayUrl,
        sync: (Command) -> Unit,
    ) {
        desiredSubs.forEach { subId, perRelayFilters ->
            val own = if (perRelayFilters.containsKey(relay)) desiredFor(subId, relay) else null
            if (!own.isNullOrEmpty()) {
                var cmd: ReqCmd? = null
                val state = subState(subId)
                val owed =
                    state.withLock(relay) {
                        val status = state.currentState(relay)
                        status == null || status == ReqSubStatus.CLOSED || state.isAuthHinted(relay)
                    }
                if (owed) {
                    val written = filtersForSync(subId, relay, own)
                    val filters = if (written === own) own else relayRefusals.narrow(relay, written)
                    val send =
                        state.withLock(relay) {
                            val status = state.currentState(relay)
                            val stillOwed = status == null || status == ReqSubStatus.CLOSED || state.isAuthHinted(relay)
                            if (!stillOwed || isStructurallyRefused(state, relay, own)) {
                                false
                            } else {
                                state.onOpenReq(relay, filters, standsFor = own.takeIf { filters !== own })
                                relayRefusals.onReqWritten(relay, subId, filters.size)
                                true
                            }
                        }
                    if (send) cmd = ReqCmd(subId, filters)
                }
                // Every part is pre-marked before the first goes out.
                val siblings = siblingsOwedAfterAuth(subId, relay)
                cmd?.let { sendAndSettle(relay, it, sync) }
                siblings.forEach { sendAndSettle(relay, it, sync) }
                dropRowIfGone(subId)
            }
        }
    }

    /** [syncAfterAuth] for [parent]'s sibling REQs on [relay]: those owed a re-send, as its own REQ is, pre-marked. */
    private fun siblingsOwedAfterAuth(
        parent: String,
        relay: NormalizedRelayUrl,
    ): List<ReqCmd> {
        if (relayRefusals.maxFilters(relay) == null && splits[relay] == null) return emptyList()
        val reqs = reqsOf(parent, relay)
        if (reqs.size <= 1) return emptyList()
        val out = ArrayList<ReqCmd>()
        for (i in 1 until reqs.size) {
            val id = registerSibling(parent, i)
            val state = subState(id)
            val filters = reqs[i]
            val send =
                state.withLock(relay) {
                    val status = state.currentState(relay)
                    val owed = status == null || status == ReqSubStatus.CLOSED || state.isAuthHinted(relay)
                    if (!owed || isStructurallyRefused(state, relay, filters)) {
                        false
                    } else {
                        state.onOpenReq(relay, filters)
                        relayRefusals.onReqWritten(relay, id, filters.size)
                        true
                    }
                }
            if (send) out.add(ReqCmd(id, filters))
        }
        return out
    }

    /** [own], or what [subId]'s listener would write instead; never lets a listener break the sync. */
    private fun filtersForSync(
        subId: String,
        relay: NormalizedRelayUrl,
        own: List<Filter>,
    ): List<Filter> {
        val listener = desiredSubListeners.get(subId) ?: return own
        return try {
            listener.filtersForSync(relay, own)?.takeIf { it.isNotEmpty() } ?: own
        } catch (e: Exception) {
            Log.w("PoolRequests", "filtersForSync failed for $subId on ${relay.url}; sending its filters as given", e)
            own
        }
    }

    /**
     * If cannot connect, closes subs
     */
    fun onCannotConnect(
        url: NormalizedRelayUrl,
        errorMessage: String,
    ) {
        // Snapshot the affected subs (and their last-known filters) under each
        // sub's own lock, then notify listeners outside it.
        val toNotify = mutableListOf<Pair<String, List<Filter>?>>()
        relayState.forEachEntry { subId, state ->
            // These are all my subs.. need to figure out which relays have them
            val subs = desiredSubs.get(subId)
            if (subs != null && url in subs.keys) {
                toNotify.add(subId to state.withLock(url) { state.lastKnownFilterStates(url) })
            }
        }

        toNotify.forEach { (subId, forFilters) ->
            desiredSubListeners.get(subId)?.onCannotConnect(
                relay = url,
                message = errorMessage,
                forFilters = forFilters,
            )
        }
    }

    fun sendToRelayIfChanged(
        subId: String,
        relaysToUpdate: Set<NormalizedRelayUrl>,
        sync: (NormalizedRelayUrl, Command) -> Unit,
    ) {
        // Don't create a row for an id that isn't ours: NostrClient.unsubscribe calls this
        // on BOTH registries with the same id, so a COUNT id would otherwise materialize a
        // permanent (and never-scanned-past) row in the REQ registry, and vice-versa.
        //
        // A DESIRED sub always gets one, though: [addOrUpdate] created it, and if a
        // concurrent unsubscribe of the same id released it in between, re-creating is
        // exactly right -- an empty row means "nothing in flight", so the REQ below is
        // still decided and sent. Returning early there would leave a wanted feed silent.
        val state =
            relayState.get(subId)
                ?: if (desiredSubs.containsKey(subId)) subState(subId) else return

        var lastReq: ReqCmd? = null
        relaysToUpdate.forEach { relay ->
            // Decide + pre-mark atomically under the sub's lock, then send outside it.
            var cmd = state.withLock(relay) { decideCommandLocked(state, subId, relay) }
            if (cmd is ReqCmd) {
                // The same filters for the next relay too: one command, serialized once for all.
                val last = lastReq
                if (last != null && last.filters === cmd.filters) {
                    last.keepsJson = true
                    cmd = last
                } else {
                    lastReq = cmd
                }
            }
            // Every part is decided (and pre-marked) before the first goes out, so a fast relay's
            // EOSE for it finds the others in flight rather than a subscription in one REQ.
            val siblings = siblingCommands(subId, relay)
            if (cmd != null) {
                sendAndSettle(relay, cmd) { sync(relay, it) }
            }
            siblings.forEach { sibling -> sendAndSettle(relay, sibling) { sync(relay, it) } }
        }

        // Every affected relay has now been told.
        dropRowIfGone(subId)
    }

    /**
     * Drops [subId]'s row if the sub is gone, so the registry keeps holding live subscriptions
     * only. Frames that were already on the wire when the CLOSE went out land in
     * [onIncomingMessage], find no row and no listener, and correctly no-op.
     */
    private fun dropRowIfGone(subId: String) {
        if (!desiredSubs.containsKey(subId)) {
            relayState.remove(subId)
            forgetSiblings(subId)
            // A concurrent subscribe() may have re-added this id between the check and
            // the removal. Leave it the empty row it expects rather than a missing one:
            // empty means "nothing in flight", so its REQ is still decided and sent.
            if (desiredSubs.containsKey(subId)) subState(subId)
        }
    }

    /**
     * Sends [cmd], just decided, then checks that [relay] was left with what the subscription wants
     * now. Commands are decided under the sub's lock but written outside it, so another thread
     * changing the same sub meanwhile can have its command written on the other side of this one:
     *  - this CLOSE ended a REQ that is wanted again: a subscribe found the old REQ still open and
     *    sent nothing, or its REQ went out ahead of the CLOSE. The REQ is decided again after it;
     *  - this REQ reopened a sub whose CLOSE went out ahead of it: closed again, or the relay would
     *    stream it to nobody for the life of the connection.
     *
     * Every path that writes a REQ goes through here, the replays included: they read what the
     * subscription wants before they mark it sent, so one dropped in between finds nothing to CLOSE.
     */
    private inline fun sendAndSettle(
        relay: NormalizedRelayUrl,
        cmd: Command,
        send: (Command) -> Unit,
    ) {
        send(cmd)
        if (cmd is CloseCmd) {
            if (desiredFor(cmd.subId, relay).isNullOrEmpty()) return
            val state = relayState.get(cmd.subId) ?: return
            val again = state.withLock(relay) { decideCommandLocked(state, cmd.subId, relay) }
            if (again is ReqCmd) send(again)
        } else if (cmd is ReqCmd && desiredFor(cmd.subId, relay).isNullOrEmpty()) {
            send(CloseCmd(cmd.subId))
        }
    }

    /** [sendAndSettle] on a relay that just answered: a CLOSE never dials it again. */
    private fun answerWith(
        relay: IRelayClient,
        cmd: Command,
    ) = sendAndSettle(relay.url, cmd) { if (it is CloseCmd) relay.sendIfConnected(it) else relay.sendOrConnectAndSync(it) }

    /**
     * Decides which command (if any) must be sent to [relay] to bring it in line
     * with the desired filters for [subId], and — for a REQ — pre-marks the
     * subscription state as SENT before returning.
     *
     * Pre-marking is what makes the check-then-send atomic: a second thread that
     * runs this method for the same sub sees the SENT state (or the
     * already-updated filters) and declines to send a duplicate REQ. Two REQs on
     * one sub id race on the wire and produce duplicate EOSEs/events (or, if a
     * CLOSE interleaves, an empty result that silently truncates a paged
     * download) — that is the bug this guards against.
     *
     * MUST be called while holding [state]'s lock ([RequestSubscriptionState.withLock]);
     * [state] must be [subId]'s state instance. Takes the instance instead of
     * re-resolving it so it never re-enters the (non-reentrant) lock.
     */
    private fun decideCommandLocked(
        state: RequestSubscriptionState<NormalizedRelayUrl>,
        subId: String,
        relay: NormalizedRelayUrl,
    ): Command? {
        // The subscription's own filters behind the REQ in flight, not a listener's rewrite of them.
        val oldFilters = state.ownFilters(relay, state.currentFilters(relay))
        // As the relay will serve them: kinds it refused by name are stripped, and past its cap
        // this id's part of the subscription's REQs.
        val newFilters = desiredFor(subId, relay)

        return when {
            newFilters.isNullOrEmpty() -> {
                // some relays are not in this sub anymore. Stop their subscriptions
                // only if the old filters are not already closed.
                when {
                    oldFilters.isNullOrEmpty() -> {
                        null
                    }

                    state.currentState(relay) == ReqSubStatus.CLOSED -> {
                        // The relay already ended it (or, parked behind a back-off, never saw
                        // it): a CLOSE would only earn `error: no such subscription`. Forget the
                        // filters the CLOSED kept, so wanting them again sends a REQ.
                        state.onSubscriptionClosed(relay)
                        null
                    }

                    else -> {
                        CloseCmd(subId)
                    }
                }
            }

            oldFilters.isNullOrEmpty() || FiltersChanged.needsToResendRequest(oldFilters, newFilters) -> {
                // A REQ is warranted: a brand new sub, or the filters changed
                // enough (not just a `since` bump) to need a resend. But if a REQ
                // is already in flight, don't send another — multiple REQs on one
                // sub id trigger multiple EOSEs and we can no longer tell which
                // reply belongs to which REQ. The pending change is picked up
                // later by the EOSE handler, which runs this method again once the
                // sub reaches LIVE.
                val current = state.currentState(relay)
                if (current == ReqSubStatus.SENT || current == ReqSubStatus.QUERYING_PAST) {
                    null
                } else if (isStructurallyRefused(state, relay, newFilters)) {
                    // The relay keeps CLOSING this exact filter; stop offering it. A
                    // meaningful filter change makes isStructurallyRefused false again.
                    null
                } else {
                    // Pre-mark SENT + filters so a concurrent decider skips.
                    state.onOpenReq(relay, newFilters)
                    relayRefusals.onReqWritten(relay, subId, newFilters.size)
                    ReqCmd(subId, newFilters)
                }
            }

            else -> {
                // Filters are effectively the same; nothing to do.
                null
            }
        }
    }

    /**
     * True once [relay] has CLOSED this exact [filters] shape at least
     * [maxRefusalsBeforeSuppress] times without a success in between. Filter equality
     * reuses [FiltersChanged.needsToResendRequest], so a mere `since` bump still counts
     * as the same refused shape while any real change re-enables the REQ.
     *
     * MUST be called while holding [state]'s lock.
     */
    private fun isStructurallyRefused(
        state: RequestSubscriptionState<NormalizedRelayUrl>,
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): Boolean {
        if (filters.isEmpty()) return false
        // Relay-wide capability block (search-only / no-reads) — independent of which sub.
        if (relayRefusals.shouldSuppress(relay, filters)) return true
        // Per-subscription: this relay keeps CLOSING this exact filter shape.
        if (state.refusalCount(relay) < maxRefusalsBeforeSuppress) return false
        val refused = state.refusedFilters(relay) ?: return false
        return !FiltersChanged.needsToResendRequest(refused, filters)
    }

    /**
     * Records a CLOSED as a refusal of [forFilters] when its reason is a structural
     * "this relay won't serve this REQ" (unprefixed benign closes and the two
     * self-resolving prefixes are ignored):
     *  - `auth-required` — the auth subsystem re-signs and replays; suppressing it would
     *    block the legitimate post-auth retry.
     *  - `rate-limited` — the adaptive limiter spaces the REQ out; it's not doomed.
     *  - no recognized prefix — lifecycle noise (`Subscription closed`, `not found`, …);
     *    don't risk silencing a live sub on an unstructured message.
     *  - an `error:` that reports a timeout (Buzz closes a REQ that hits its query deadline
     *    with `error: query timed out` instead of EOSE) — a slow moment, not a refusal of the
     *    filter; counting it would stop re-sending a REQ the relay serves when less loaded.
     *
     * MUST be called while holding [state]'s lock.
     */
    private fun recordRefusalIfStructural(
        state: RequestSubscriptionState<NormalizedRelayUrl>,
        relay: NormalizedRelayUrl,
        reason: String,
        forFilters: List<Filter>?,
    ) {
        if (forFilters.isNullOrEmpty()) return
        val prefix = MachineReadablePrefix.parse(reason) ?: return
        val structural =
            when (prefix) {
                MachineReadablePrefix.AUTH_REQUIRED,
                MachineReadablePrefix.RATE_LIMITED,
                MachineReadablePrefix.DUPLICATE,
                MachineReadablePrefix.POW,
                MachineReadablePrefix.MUTE,
                -> false

                MachineReadablePrefix.ERROR -> !isTimeout(reason)

                MachineReadablePrefix.BLOCKED,
                MachineReadablePrefix.INVALID,
                MachineReadablePrefix.RESTRICTED,
                MachineReadablePrefix.UNSUPPORTED,
                -> true
            }
        if (!structural) return
        val sameAsLast = state.refusedFilters(relay)?.let { !FiltersChanged.needsToResendRequest(it, forFilters) } ?: false
        state.recordRefusal(relay, forFilters, sameAsLast)
    }

    private fun isTimeout(reason: String): Boolean = reason.contains("timed out", ignoreCase = true) || reason.contains("timeout", ignoreCase = true)

    fun destroy() {
        relayState.clear()
        parts.clear()
        siblingCount.clear()
        splits.clear()
        desiredSubs.clear()
        desiredSubListeners.clear()
        updateRelays()
    }

    private companion object {
        // NIP-01: a subscription id is at most 64 characters.
        private const val MAX_SUB_ID_LENGTH = 64

        /**
         * The id of sibling REQ [index] of the subscription [parent]: [parent] with a suffix, kept
         * within NIP-01's 64 characters (a long [parent] is cut and a hash of it added).
         */
        fun siblingId(
            parent: String,
            index: Int,
        ): String {
            val suffix = "~$index"
            if (parent.length + suffix.length <= MAX_SUB_ID_LENGTH) return parent + suffix
            val hash =
                parent
                    .hashCode()
                    .toUInt()
                    .toString(16)
                    .padStart(8, '0')
            return parent.take(MAX_SUB_ID_LENGTH - suffix.length - hash.length) + hash + suffix
        }
    }
}
