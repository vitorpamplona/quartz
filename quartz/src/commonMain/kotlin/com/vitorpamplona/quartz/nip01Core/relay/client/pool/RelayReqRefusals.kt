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

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Per-relay REQ suppression for **relay-wide capability refusals** — a relay that
 * won't serve a whole *class* of REQs no matter which subscription sends them.
 *
 * This is the sibling of the per-subscription refusal memory in
 * [com.vitorpamplona.quartz.nip01Core.relay.client.reqs.RequestSubscriptionState]:
 * that one stops replaying *one refused filter* across reconnects; this one stops a
 * relay being hammered by *many different* subscriptions it structurally can't answer.
 * The motivating case: a NIP-50 search-only relay pulled into the general read set
 * CLOSES every feed REQ with `error: search filter is required` — 13 CLOSEDs across 6
 * subscriptions on a *single* connection, where per-filter memory can't help because
 * every filter differs.
 *
 * Two capability classes are recognized from the CLOSED/NOTICE text (substring match,
 * mirroring [com.vitorpamplona.quartz.nip01Core.relay.client.accessories.AdaptiveRelayLimiter]'s
 * marker approach — the discriminating detail is in the human message, not the prefix):
 *
 *  - [Policy.SEARCH_ONLY] — the relay requires a NIP-50 `search` field. Only REQs whose
 *    every filter lacks `search` are suppressed; a genuine search REQ still goes through,
 *    so this block is safe to keep for the whole session.
 *  - [Policy.NO_READS] — the relay serves no REQs at all (write-only / "queries not
 *    allowed"). Every REQ is suppressed.
 *
 * Two narrower refusals are learnt from a single message, because the message names what
 * to leave out: the kinds a relay does not serve ([disallowedKinds]), and the most filters it
 * takes in one REQ ([maxFilters]). The cap is the one a refusal states, or, from a refusal
 * that only says there were too many (strfry's `bad req: arr too big`), a guess made from how
 * many filters the refused REQ carried ([onRefused], [learnFromNotice]), never under the largest
 * REQ the relay has served; or the cap the relay states up front ([onRelayLimits]). [narrow] applies
 * both to one REQ; [narrowIntoReqs] splits what does not fit under the cap into further REQs.
 *
 * A relay is only blocked after [threshold] matching refusals, so a single fluke never
 * silences it. The block is session-scoped (the lifetime of the owning
 * [com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolRequests]); these are stable
 * relay properties, and both policies leave the REQs the relay *does* serve untouched,
 * so there is deliberately no auto-clear on the per-event hot path.
 *
 * Fed from the relay socket-reader threads (via CLOSED frames) and read from the send
 * threads, so all state is in [ConcurrentMap]s.
 */
class RelayReqRefusals(
    private val threshold: Int = 2,
) {
    enum class Policy {
        /** The relay only answers REQs that carry a NIP-50 `search` term. */
        SEARCH_ONLY,

        /** The relay answers no REQs at all. */
        NO_READS,
    }

    // How far each relay has progressed toward a block: the candidate class and its count.
    private val progress = ConcurrentMap<NormalizedRelayUrl, Progress>()

    // Relays that have reached [threshold] refusals of one class; NO_READS wins over SEARCH_ONLY.
    private val blocked = ConcurrentMap<NormalizedRelayUrl, Policy>()

    private val blockedSet = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    /**
     * The relays currently blocked (any class), as a reactive set. The app subtracts this
     * from a feed's read-relay set so a proven-useless relay is dropped entirely — closing
     * the idle socket — not merely having its REQs suppressed. Monotonic within a session.
     */
    val blockedFlow: StateFlow<Set<NormalizedRelayUrl>> = blockedSet

    private class Progress(
        val candidate: Policy,
        val hits: Int,
    )

    /**
     * Feed a CLOSED (or NOTICE) reason for [relay]; escalates to a block once the class
     * repeats. Returns true only when this call changed the relay's block: newly blocked it, or
     * tightened a [Policy.SEARCH_ONLY] block to [Policy.NO_READS], so the caller rebuilds the
     * desired-relay set (dropping the relay closes its socket). A relay kept wanted only by
     * search subscriptions is dropped once it turns out to serve no REQ at all.
     */
    fun onRefused(
        relay: NormalizedRelayUrl,
        reason: String,
    ): Boolean = onRefused(relay, reason, null)

    /**
     * [onRefused] for a CLOSED, which names its subscription: [refused] is the REQ it answers, that
     * sub's oldest one without an answer ([answerOldest]). When [reason] refuses it for having too
     * many filters without saying how many may go (`unsupported: too many filters`, strfry's
     * `bad req: arr too big`), the cap is guessed from its size.
     */
    internal fun onRefused(
        relay: NormalizedRelayUrl,
        reason: String,
        refused: WrittenReq?,
    ): Boolean {
        learnDisallowedKinds(relay, reason)
        learnMaxFilters(relay, reason, refused)
        val candidate = classify(reason) ?: return false
        // NO_READS is the strictest verdict; once reached, nothing softens it.
        if (blocked[relay] == Policy.NO_READS) return false

        val next =
            progress.merge(relay, Progress(candidate, 1)) { old, _ ->
                if (old.candidate == candidate) Progress(candidate, old.hits + 1) else Progress(candidate, 1)
            }
        if (next.hits >= threshold) {
            val before = blocked[relay]
            if (before != candidate) {
                blocked[relay] = candidate
                if (before == null) blockedSet.update { it + relay }
                return true
            }
        }
        return false
    }

    /**
     * True when [relay] has been shown to refuse the class of REQ that [filters] represents.
     * [Policy.SEARCH_ONLY] suppresses only when every filter lacks a `search` term.
     */
    fun shouldSuppress(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): Boolean =
        // Everything this REQ asks for is a kind the relay refused.
        (filters.isNotEmpty() && narrow(relay, filters).isEmpty()) ||
            when (blocked[relay]) {
                Policy.NO_READS -> true
                Policy.SEARCH_ONLY -> filters.isNotEmpty() && filters.all { it.search.isNullOrEmpty() }
                null -> false
            }

    fun blockedRelays(): Map<NormalizedRelayUrl, Policy> = blocked.snapshot()

    // Kinds a relay has said it will not serve at all ("kind not allowed: 21059").
    private val disallowedKinds = ConcurrentMap<NormalizedRelayUrl, Set<Int>>()

    /**
     * Learn the kinds a relay named as not allowed in a CLOSED reason.
     *
     * A relay with a kind allowlist refuses the WHOLE REQ over one kind it doesn't
     * serve, so the kinds it does serve in that filter are lost with it. The message
     * names the kind, so one refusal is enough to learn it: nothing is guessed, and
     * [narrow] strips exactly that kind for exactly this relay.
     */
    private fun learnDisallowedKinds(
        relay: NormalizedRelayUrl,
        reason: String,
    ) {
        val kinds = parseDisallowedKinds(reason)
        if (kinds.isEmpty()) return
        disallowedKinds.merge(relay, kinds) { old, new -> old + new }
    }

    /**
     * [filters] as [relay] will actually serve them in ONE REQ: kinds the relay refused are
     * removed, and past its cap ([maxFilters]) only the first REQ of [narrowIntoReqs] is kept. A
     * filter whose kinds all got removed is dropped, never sent with an empty kind list, which would
     * ask for EVERY kind. A filter with no kind list is left alone.
     *
     * The pool sends the rest of [narrowIntoReqs] as sibling REQs; a caller that sends one REQ
     * itself gets only what fits in it.
     */
    fun narrow(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): List<Filter> {
        val withoutRefusedKinds = stripRefusedKinds(relay, filters)
        val cap = maxFilters[relay] ?: return withoutRefusedKinds
        if (withoutRefusedKinds.size <= cap) return withoutRefusedKinds
        return splitUnderCap(relay, withoutRefusedKinds, cap).first()
    }

    /**
     * [filters] as [relay] will actually serve them, as the REQs to send: kinds it refused are
     * removed ([narrow]), and past its cap ([maxFilters]) the filters are merged ([mergeForCap]) and
     * what still does not fit goes in further REQs of at most the cap each. Empty when nothing is
     * left to ask; one list when no cap applies.
     *
     * Every REQ is a subscription on the relay, so the REQs one subscription may take there are
     * bounded ([maxReqsPerSubscription]); filters past them are dropped, and logged once.
     */
    fun narrowIntoReqs(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): List<List<Filter>> {
        val withoutRefusedKinds = stripRefusedKinds(relay, filters)
        if (withoutRefusedKinds.isEmpty()) return emptyList()
        val cap = maxFilters[relay]
        if (cap == null || withoutRefusedKinds.size <= cap) return listOf(withoutRefusedKinds)
        return splitUnderCap(relay, withoutRefusedKinds, cap)
    }

    /**
     * [narrowIntoReqs], keeping every filter in the REQ [previous] (what this returned before for
     * the same subscription) had it in, so one filter added or removed changes one REQ, not every
     * REQ after it. A filter is the same one with only its `since` moved. A new filter goes in the
     * last REQ with room, or a new one; when fewer REQs would do, the last one's filters fill the
     * room of the others.
     */
    internal fun narrowIntoReqs(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
        previous: List<List<Filter>>?,
    ): List<List<Filter>> {
        val withoutRefusedKinds = stripRefusedKinds(relay, filters)
        if (withoutRefusedKinds.isEmpty()) return emptyList()
        val cap = maxFilters[relay]
        if (cap == null || withoutRefusedKinds.size <= cap) return listOf(withoutRefusedKinds)
        return splitUnderCap(relay, withoutRefusedKinds, cap, previous)
    }

    private fun splitUnderCap(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
        cap: Int,
        previous: List<List<Filter>>? = null,
    ): List<List<Filter>> {
        val merged = mergeForCap(filters)
        if (merged.size <= cap) return listOf(merged)
        val reqs = if (previous.isNullOrEmpty()) merged.chunked(cap) else assignStably(merged, previous, cap)
        val most = maxReqsPerSubscription(relay)
        if (reqs.size <= most) return reqs
        // Still too many: the REQs the relay takes beat a subscription it refuses.
        val dropped = reqs.drop(most).flatten().map { it.kinds }
        if (trimWarned.putIfAbsent("${relay.url} $dropped", Unit) == null) {
            Log.w("RelayReqRefusals") { "${relay.url} caps REQs at $cap filters and $most REQs per subscription; sending ${most * cap} of ${merged.size}, dropping kinds $dropped" }
        }
        return reqs.take(most)
    }

    /** What makes two filters the same one for [assignStably]: everything but `since`. */
    private data class Slot(
        val ids: List<String>?,
        val authors: List<String>?,
        val kinds: List<Int>?,
        val tags: Map<String, List<String>>?,
        val tagsAll: Map<String, List<String>>?,
        val until: Long?,
        val limit: Int?,
        val search: String?,
    ) {
        constructor(f: Filter) : this(f.ids, f.authors, f.kinds, f.tags, f.tagsAll, f.until, f.limit, f.search)
    }

    private fun assignStably(
        merged: List<Filter>,
        previous: List<List<Filter>>,
        cap: Int,
    ): List<List<Filter>> {
        // Which REQ each filter was in.
        val wasIn = HashMap<Slot, ArrayDeque<Int>>()
        previous.forEachIndexed { index, req -> req.forEach { wasIn.getOrPut(Slot(it)) { ArrayDeque() }.addLast(index) } }
        val reqs = MutableList(previous.size) { ArrayList<Filter>(cap) }
        val fresh = ArrayList<Filter>()
        merged.forEach { filter ->
            val index = wasIn[Slot(filter)]?.removeFirstOrNull()
            if (index != null && reqs[index].size < cap) reqs[index].add(filter) else fresh.add(filter)
        }
        fresh.forEach { filter ->
            val room = reqs.lastOrNull { it.size < cap } ?: ArrayList<Filter>(cap).also { reqs.add(it) }
            room.add(filter)
        }
        // Past the fewest REQs that hold them all, an empty REQ or room in one is to spare: the
        // last REQ's filters move into that room until it is gone.
        val fewest = (merged.size + cap - 1) / cap
        while (reqs.size > fewest) {
            reqs.removeAt(reqs.lastIndex).forEach { filter -> reqs.first { it.size < cap }.add(filter) }
        }
        return reqs
    }

    /**
     * The most REQs the pool sends [relay] for one subscription once its filters pass the relay's
     * cap: [MAX_REQS_PER_SUBSCRIPTION], or a quarter of the subscriptions the relay states it
     * allows ([onRelayLimits]), so a split subscription leaves room for the others. At least one.
     */
    fun maxReqsPerSubscription(relay: NormalizedRelayUrl): Int {
        val allowed = maxSubscriptions[relay] ?: return MAX_REQS_PER_SUBSCRIPTION
        return (allowed / 4).coerceIn(1, MAX_REQS_PER_SUBSCRIPTION)
    }

    // The concurrent subscriptions a relay states it allows (NIP-11 `max_subscriptions`, LIMITS).
    private val maxSubscriptions = ConcurrentMap<NormalizedRelayUrl, Int>()

    private fun stripRefusedKinds(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): List<Filter> {
        val refused = disallowedKinds[relay] ?: return filters
        return filters.mapNotNull { filter ->
            val kinds = filter.kinds ?: return@mapNotNull filter
            val kept = kinds.filterNot { it in refused }
            when {
                kept.size == kinds.size -> filter
                kept.isEmpty() -> null
                else -> filter.copy(kinds = kept)
            }
        }
    }

    // Shapes already reported as trimmed, so a REQ re-decided on every EOSE warns once.
    private val trimWarned = ConcurrentMap<String, Unit>()

    // The most filters a relay accepts in one REQ: the cap a refusal stated ([parseMaxFilters]), or
    // one guessed from the size of a REQ refused for "too many filters" ([guessMaxFilters]), never
    // under the largest REQ it served ([served]).
    private val maxFilters = ConcurrentMap<NormalizedRelayUrl, Int>()

    // Per relay, the largest REQ it answered with an EOSE: it takes at least that many filters.
    private val served = ConcurrentMap<NormalizedRelayUrl, Int>()

    /** A REQ written to a relay: [subId]'s, of [size] filters. */
    internal class WrittenReq(
        val subId: String,
        val size: Int,
    ) {
        // The relay sent events for it: it took the REQ, though its EOSE is still to come.
        var streaming = false

        override fun toString() = if (streaming) "$subId:$size(streaming)" else "$subId:$size"
    }

    /**
     * One relay's REQs written on this connection and not answered yet, oldest first. A NOTICE that
     * refuses one names no sub, and by the time it lands the sub may have written another REQ (after
     * a CLOSE, the next one goes at once), so what is in flight now is not what it refused.
     *
     * Each relay has its own lock, so two relays' readers never wait on each other (the pool's sub
     * states are striped for the same reason: `quartz/plans/2026-08-03-poolrequests-lock-contention.md`).
     * A relay's ledger is never removed, only emptied, so its lock's identity is stable for the
     * session. The pool calls in with a sub's stripe held, and a ledger's lock is held only for its
     * own list operations and never takes a stripe: the order is always stripe, then ledger.
     */
    private class Ledger {
        val lock = PlatformLock()
        val queue = ArrayDeque<WrittenReq>()
    }

    private val ledgers = ConcurrentMap<NormalizedRelayUrl, Ledger>()

    /** Runs [block] on [relay]'s ledger under its lock, or returns null when nothing was ever written there. */
    private inline fun <R> withLedger(
        relay: NormalizedRelayUrl,
        block: (ArrayDeque<WrittenReq>) -> R,
    ): R? {
        val ledger = ledgers[relay] ?: return null
        return ledger.lock.withLock { block(ledger.queue) }
    }

    /**
     * [subId]'s REQ of [size] filters is being written to [relay]. Called where the pool marks it in
     * flight, before the frame leaves, so its answer cannot come first.
     */
    internal fun onReqWritten(
        relay: NormalizedRelayUrl,
        subId: String,
        size: Int,
    ) {
        val ledger = ledgers.getOrPut(relay) { Ledger() }
        ledger.lock.withLock {
            ledger.queue.addLast(WrittenReq(subId, size))
            // Only REQs closed before their answer stay unanswered; never let them pile up.
            if (ledger.queue.size > MAX_UNANSWERED) ledger.queue.removeFirst()
        }
    }

    /** The REQ of [size] filters marked for [subId] on [relay] is held by a back-off: it was not written. */
    internal fun onReqHeld(
        relay: NormalizedRelayUrl,
        subId: String,
        size: Int,
    ) {
        withLedger(relay) { queue ->
            val i = queue.indexOfLast { it.subId == subId && it.size == size }
            if (i >= 0) queue.removeAt(i)
        }
    }

    /**
     * [relay] answered [subId]'s oldest unanswered REQ (an EOSE or a CLOSED: a relay answers a sub's
     * REQs in order). Returns it. An EOSE that serves the REQ in flight, of [servedInFlight] filters,
     * also shows the relay takes that many: the smaller of the two counts, since a REQ closed before
     * its EOSE leaves its record to be taken by the next REQ's.
     */
    internal fun answerOldest(
        relay: NormalizedRelayUrl,
        subId: String,
        servedInFlight: Int? = null,
    ): WrittenReq? {
        val answered =
            withLedger(relay) { queue ->
                val i = queue.indexOfFirst { it.subId == subId }
                if (i >= 0) queue.removeAt(i) else null
            }
        val floor = if (answered != null && servedInFlight != null) minOf(answered.size, servedInFlight) else null
        // Read first: on almost every EOSE the floor does not move, and then nothing is written.
        if (floor != null && floor > (served[relay] ?: 0)) {
            served.merge(relay, floor) { old, new -> maxOf(old, new) }
        }
        return answered
    }

    /**
     * [relay] sent the first event for [subId]'s REQ in flight, its last one written, which replaced
     * no live sub: it took that REQ, and a notice is no longer pinned on it. It stays on the ledger
     * for its EOSE.
     */
    internal fun onStreaming(
        relay: NormalizedRelayUrl,
        subId: String,
    ) {
        withLedger(relay) { queue -> queue.lastOrNull { it.subId == subId }?.streaming = true }
    }

    /** The largest REQ written to [relay] and not answered, taken off the ledger, with what was left there. */
    private fun takeLargestUnanswered(relay: NormalizedRelayUrl): Pair<WrittenReq, List<WrittenReq>>? =
        withLedger(relay) { queue ->
            val largest = queue.filter { !it.streaming }.maxByOrNull { it.size } ?: return@withLedger null
            val considered = queue.toList()
            queue.remove(largest)
            largest to considered
        }

    private fun learnMaxFilters(
        relay: NormalizedRelayUrl,
        reason: String,
        refused: WrittenReq?,
    ) {
        val stated = parseMaxFilters(reason)
        if (stated != null) {
            lowerMaxFilters(relay, stated)
        } else if (refused != null && FILTER_COUNT_REFUSAL.containsMatchIn(reason)) {
            guessMaxFilters(relay, reason, refused) { "the CLOSED answers $refused, the oldest REQ of ${refused.subId} without an answer" }
        }
    }

    /** Lowers [relay]'s cap to [cap] unless it is lower already (a cap never goes up); returns the cap now in force. */
    private fun lowerMaxFilters(
        relay: NormalizedRelayUrl,
        cap: Int,
    ): Int = maxFilters.merge(relay, cap) { old, new -> minOf(old, new) }

    fun disallowedKinds(relay: NormalizedRelayUrl): Set<Int> = disallowedKinds[relay] ?: emptySet()

    /**
     * The limits [relay] states up front: its NIP-11 document's `limitation.max_filters` and
     * `limitation.max_subscriptions`, or a LIMITS message. A stated filter cap is used as if a
     * refusal had named it, so REQs are split under it before the relay refuses one; like every
     * cap, it only goes down. Null leaves what is known as it is. Returns true when the filter
     * cap went down or the REQs one subscription may take ([maxReqsPerSubscription]) changed, so the
     * caller re-sends the REQs that went over them (and closes the ones past them).
     */
    fun onRelayLimits(
        relay: NormalizedRelayUrl,
        maxFilters: Int?,
        maxSubscriptions: Int?,
    ): Boolean {
        val reqsBefore = maxReqsPerSubscription(relay)
        if (maxSubscriptions != null && maxSubscriptions >= 1) this.maxSubscriptions[relay] = maxSubscriptions
        val reqsChanged = maxReqsPerSubscription(relay) != reqsBefore
        if (maxFilters == null || maxFilters < 1) return reqsChanged
        val before = this.maxFilters[relay]
        return lowerMaxFilters(relay, maxFilters) != before || reqsChanged
    }

    /**
     * The most filters [narrow] lets through to [relay] in one REQ, or null when no cap was learnt: the
     * cap a refusal stated, or one guessed from the size of a REQ refused for having too many, never
     * under the largest REQ the relay served. A guess can be lower than the relay's real cap.
     */
    fun maxFilters(relay: NormalizedRelayUrl): Int? = maxFilters[relay]

    /**
     * Learn a filter cap from a NOTICE. Some relays (Buzz) refuse an over-cap REQ with a NOTICE
     * instead of a CLOSED, so it names no subscription. Returns the cap when this notice taught
     * one, so the caller can re-send whichever REQs went over it.
     */
    fun onNotice(
        relay: NormalizedRelayUrl,
        message: String,
    ): Int? = parseMaxFilters(message)?.let { lowerMaxFilters(relay, it) }

    /**
     * [onNotice], plus the NOTICE that says a REQ had too many filters but not how many may go
     * (strfry before 1.1.0: `ERROR: bad req: arr too big`). It names no subscription either, so it
     * is pinned on the largest REQ written to [relay] and not answered yet: a relay that refuses n
     * filters refuses more, so if any of them was refused, that one was. It may have been replaced
     * since (a CLOSE, then the sub's next REQ at once), which is why the REQs in flight now are not
     * the candidates. The notice answers it: every oversized REQ draws its own notice, and the
     * notices still due for REQs a lowered cap replaced each take their own REQ, so they never
     * lower the cap twice.
     *
     * Returns the cap when this notice taught one, as [onNotice] does.
     */
    internal fun learnFromNotice(
        relay: NormalizedRelayUrl,
        message: String,
    ): Int? {
        onNotice(relay, message)?.let { return it }
        if (!FILTER_COUNT_REFUSAL.containsMatchIn(message)) return null
        val (refused, considered) = takeLargestUnanswered(relay) ?: return null
        return guessMaxFilters(relay, message, refused) { "the largest of the REQs without an answer $considered; ${considered.size - 1} other(s) still without an answer" }
    }

    /** [relay]'s connection dropped or is starting again: no answer is due for a REQ written on the old one. */
    internal fun onDisconnected(relay: NormalizedRelayUrl) {
        withLedger(relay) { queue -> queue.clear() }
    }

    /**
     * Lowers [relay]'s cap after it refused [refused] for its number of filters without saying how
     * many it takes: to [FIRST_GUESS] from above it, else to half, and never under the largest REQ
     * the relay served. A refusal of no more than that teaches nothing: the relay refused something
     * else. Returns the cap when it went down.
     */
    private fun guessMaxFilters(
        relay: NormalizedRelayUrl,
        message: String,
        refused: WrittenReq,
        why: () -> String,
    ): Int? {
        val refusedCount = refused.size
        val floor = served[relay] ?: 0
        val before = maxFilters[relay]
        val cap =
            // One filter refused for being too many says nothing about the count.
            if (refusedCount <= 1 || refusedCount <= floor) {
                null
            } else {
                val guess = if (refusedCount > FIRST_GUESS) FIRST_GUESS else refusedCount / 2
                lowerMaxFilters(relay, maxOf(guess, floor)).takeIf { it != before }
            }
        Log.d("RelayReqRefusals") {
            "${relay.url} refused $refused for too many filters (\"$message\"): ${why()}; served up to $floor; cap ${before ?: "none"} -> ${cap ?: before ?: "none"}"
        }
        return cap
    }

    private fun classify(reason: String): Policy? {
        val t = reason.lowercase()
        if (SEARCH_REQUIRED_MARKERS.any { it in t }) return Policy.SEARCH_ONLY
        if (NO_READ_MARKERS.any { it in t }) return Policy.NO_READS
        return null
    }

    companion object {
        // The first cap guessed from a refusal that states none: strfry's old fixed cap, and the
        // one relay.snort.social states. The next refusal halves it to 10, the max_filters of
        // the strict relays that publish one.
        private const val FIRST_GUESS = 20

        /** The most REQs one subscription takes on a relay whose filter cap it passes. */
        const val MAX_REQS_PER_SUBSCRIPTION = 4

        // More unanswered REQs than this on one relay are ones closed before their answer: the oldest go.
        private const val MAX_UNANSWERED = 256

        // A refusal of a REQ for its number of filters, whether or not it states the cap: "too many
        // filters", "invalid number of filters: 4", "bad req: arr too big" (strfry).
        private val FILTER_COUNT_REFUSAL = Regex("""(?:too many|number of|max(?:imum)?) filters|arr too big""", RegexOption.IGNORE_CASE)

        /** True when [message] refuses a REQ for its number of filters, whether or not it states the cap. */
        internal fun isFilterCountRefusal(message: String): Boolean = FILTER_COUNT_REFUSAL.containsMatchIn(message) || parseMaxFilters(message) != null

        // "kind not allowed: 21059", "kinds not allowed: 7374, 30382", "kind 21059 is not allowed"
        private val KINDS_AFTER_MARKER = Regex("""kinds? (?:is |are )?not allowed:?\s*([0-9][0-9,\s]*)""")
        private val KIND_BEFORE_MARKER = Regex("""kind ([0-9]+) (?:is )?not allowed""")

        // "invalid number of filters: 4" (strfry policy) — the relay refused N, so it takes fewer.
        private val INVALID_FILTER_COUNT = Regex("""invalid number of filters:?\s*([0-9]+)""")

        // "REQ contains 12 filters, maximum is 10" (Buzz, sent as a NOTICE) — names the cap itself.
        private val FILTER_COUNT_WITH_MAXIMUM = Regex("""([0-9]+) filters?,?\s*(?:the )?max(?:imum)?(?: is|:)?\s*([0-9]+)""")

        // "too many filters (max 20)", "too many filters (18 > max 10)", "Too many filters: Number of
        // filters per susbscription must be less then or equal to 5": the cap after the filter words.
        private val TOO_MANY_FILTERS_WITH_CAP = Regex("""too many filters\b.*?(?:max(?:imum)?(?: is|:)?|less th[ae]n or equal to)\s*([0-9]+)""")

        fun parseMaxFilters(reason: String): Int? {
            // Every shape below names the filters; most refusals don't, and skip the regexes.
            if (!reason.contains("filter", ignoreCase = true)) return null
            val lower = reason.lowercase()
            val stated =
                FILTER_COUNT_WITH_MAXIMUM.find(lower)?.groupValues?.get(2)
                    ?: TOO_MANY_FILTERS_WITH_CAP.find(lower)?.groupValues?.get(1)
            if (stated != null) return stated.toIntOrNull()?.takeIf { it >= 1 }
            val refusedCount =
                INVALID_FILTER_COUNT
                    .find(lower)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull() ?: return null
            return (refusedCount - 1).takeIf { it >= 1 }
        }

        /**
         * Merges filters that ask for the same thing except for ONE set of values (the kinds,
         * one tag's values, the authors, or the ids) into a single filter with the union of those values
         * and the earliest `since`. The result matches a superset of what each original
         * matched, so nothing asked for is lost; an event the union adds is one some other
         * filter in the same REQ already wanted, or a harmless duplicate.
         *
         * A filter with a `limit` is never merged: a limit per filter and a limit over the
         * union are different requests.
         */
        fun mergeForCap(filters: List<Filter>): List<Filter> {
            val out = mutableListOf<Filter>()
            val remaining = filters.toMutableList()
            while (remaining.isNotEmpty()) {
                val head = remaining.removeAt(0)
                if (head.limit != null) {
                    out.add(head)
                    continue
                }
                var merged = head
                val iterator = remaining.iterator()
                while (iterator.hasNext()) {
                    val candidate = iterator.next()
                    val union = unionIfMergeable(merged, candidate) ?: continue
                    merged = union
                    iterator.remove()
                }
                out.add(merged)
            }
            return out
        }

        private fun unionIfMergeable(
            a: Filter,
            b: Filter,
        ): Filter? {
            if (b.limit != null) return null
            if (a.until != b.until || a.search != b.search || a.tagsAll != b.tagsAll) return null
            val sameKinds = a.kinds?.toSet() == b.kinds?.toSet()
            val since = if (a.since == null || b.since == null) null else minOf(a.since, b.since)

            val sameIds = a.ids?.toSet() == b.ids?.toSet()
            val sameAuthors = a.authors?.toSet() == b.authors?.toSet()
            val aTags = a.tags ?: emptyMap()
            val bTags = b.tags ?: emptyMap()
            if (aTags.keys != bTags.keys) return null
            val differingTags = aTags.keys.filter { aTags[it]?.toSet() != bTags[it]?.toSet() }

            val differences = (if (sameKinds) 0 else 1) + (if (sameIds) 0 else 1) + (if (sameAuthors) 0 else 1) + differingTags.size
            return when {
                differences == 0 -> {
                    a.copy(since = since)
                }

                differences > 1 -> {
                    null
                }

                !sameKinds -> {
                    if (a.kinds == null || b.kinds == null) null else a.copy(kinds = (a.kinds + b.kinds).distinct(), since = since)
                }

                !sameIds -> {
                    if (a.ids == null || b.ids == null) null else a.copy(ids = (a.ids + b.ids).distinct(), since = since)
                }

                !sameAuthors -> {
                    if (a.authors == null || b.authors == null) null else a.copy(authors = (a.authors + b.authors).distinct(), since = since)
                }

                else -> {
                    val key = differingTags.single()
                    a.copy(tags = aTags + (key to (aTags.getValue(key) + bTags.getValue(key)).distinct()), since = since)
                }
            }
        }

        fun parseDisallowedKinds(reason: String): Set<Int> {
            val t = reason.lowercase()
            val kinds = mutableSetOf<Int>()
            KINDS_AFTER_MARKER.findAll(t).forEach { m ->
                m.groupValues[1].split(',', ' ').mapNotNullTo(kinds) { it.trim().toIntOrNull() }
            }
            KIND_BEFORE_MARKER.findAll(t).forEach { m -> m.groupValues[1].toIntOrNull()?.let { kinds.add(it) } }
            return kinds
        }

        // The relay only serves NIP-50 search REQs (a plain feed REQ is refused).
        private val SEARCH_REQUIRED_MARKERS =
            listOf(
                "search filter is required",
                "search filter required",
                "requires a search",
                "search query is required",
                "search term is required",
            )

        // The relay answers no REQs at all (write-only / queries disabled). Kept narrow
        // and unconditional so it never catches an auth-gated "authenticate first" message,
        // which is resolved by the auth subsystem, not by giving up on the relay.
        private val NO_READ_MARKERS =
            listOf(
                "does not accept req",
                "not accepting req",
                "queries not allowed",
                "queries are not allowed",
                "does not allow queries",
                "reqs are not allowed",
            )
    }
}
