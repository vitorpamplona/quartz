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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.AuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.authSuccessMark
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.awaitAuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip50Search.SearchQuery
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * Downloads [batch] ids and returns the matching events on `EOSE`/close/timeout.
 * All events for a single relay arrive on its one reader thread, so collecting
 * here needs no synchronisation.
 *
 * Usually one `REQ`, but two kinds of relay make it more:
 *
 *  - **A relay that caps every `REQ`, ids included.** Some answer a 500-id `REQ`
 *    with their page size (100, 200), `limit` or not, then send `EOSE` as if that
 *    were all. So after an `EOSE` that left
 *    ids unserved, the ones still missing are asked for again, for as long as
 *    each round brings something new. A round that brings nothing ends it: those
 *    ids are ones the relay will not serve (it names them in a reconcile but
 *    cannot load them, or deleted them since).
 *  - **A relay that refuses an ids-only filter** as a "wildcard subscription", and
 *    serves the same ids once the `REQ` names the sync filter's `kinds`. So the `REQ` carries [reconciledFrom]'s `kinds`, which
 *    every id a reconcile of [reconciledFrom] named matches. A filter with no kinds may hold
 *    a long `authors` list, too heavy to repeat on every batch, so its ids go out
 *    bare and its `authors` and tags are added only to re-ask a `CLOSED` batch.
 *  - **A relay that reads only with a NIP-50 token**, such as search.brainstorm.world,
 *    which refuses any `REQ` without `include:spam` or an `observer:` token as
 *    `auth-required:`. A [reconciledFrom] `search` of only such `key:value` tokens goes
 *    out with every `REQ`. One with words does not, at first: a relay may refuse `search`
 *    on a `REQ`, or apply ranked text to it differently, and the ids alone already name
 *    the events. It is added once the bare `REQ` is refused (`auth-required:` or
 *    `CLOSED`); the ids a reconcile of that filter named all match it.
 *
 * A refusal that asks for a login, `auth-required:` or in the relay's own words, is re-asked once
 * per connection, after this client's NIP-42 responder (if it has one) authenticates. So is a
 * batch whose `EOSE` carries NIP-67's `auth` hint: more may be served to a signed-in reader, so
 * the ids it left out are not known to be missing.
 *
 * A dropped connection is re-asked too, a few times, after a short pause: some relays close
 * the socket once several large downloads stream at once (one `REQ` at a time never trips
 * them), which used to lose every batch in flight. Batches that share a [pace] also stop
 * overlapping from the first drop on; a relay that never drops keeps all of them. A batch the
 * relay closes for good is treated the same way: past its subscription limit a relay refuses
 * the `REQ`s that overlap and serves them alone. Some ignore those instead, so a batch that goes
 * silent is asked once more, alone too.
 *
 * The list alone does not say whether the relay answered: it is short both when the relay does
 * not have an id and when it never served the batch. [negentropySync] and
 * [negentropySyncFanOut] tell the two apart, and fail on the second.
 *
 * Events are deduped across the rounds (a [HashSet] bounded by the batch size, so
 * still O(pipeline) memory). A REQ-by-ids should return each id once, but the client
 * may re-send the REQ on a reconnect/filter-sync mid-flight, which makes the relay
 * replay the batch; without this the same event would be delivered twice. We rely on
 * NIP-77 yielding a distinct id set across batches, so no global dedup is needed.
 */
suspend fun INostrClient.fetchByIds(
    relay: NormalizedRelayUrl,
    batch: List<HexKey>,
    idleTimeoutMs: Long,
    reconciledFrom: Filter? = null,
    pace: DownloadPace? = null,
): List<Event> = fetchByIdsAnswered(relay, batch, idleTimeoutMs, reconciledFrom, pace).events

/**
 * What [fetchByIds] brought.
 *
 * @property unanswered the ids the relay neither served nor said it was done with (`EOSE`):
 *   refused, dropped or silent to the last ask, or held back behind an `auth` hint, so it may hold
 *   them. An id a plain `EOSE` left out is not one: the relay answered that it has nothing for it.
 */
internal class ByIdAnswer(
    val events: List<Event>,
    val unanswered: List<HexKey>,
)

/** [fetchByIds], also saying which ids the relay never answered for. */
internal suspend fun INostrClient.fetchByIdsAnswered(
    relay: NormalizedRelayUrl,
    batch: List<HexKey>,
    idleTimeoutMs: Long,
    reconciledFrom: Filter?,
    pace: DownloadPace?,
): ByIdAnswer {
    val collected = ArrayList<Event>(batch.size)
    // Ids asked for and not yet received. An event the relay sends that we did not ask
    // for is not collected: it would stop the rounds early and skew the caller's walk.
    val pending = batch.toHashSet()
    val seen = HashSet<HexKey>(batch.size)
    var missing = batch

    var widened = false
    // Signed in, and re-asked, on this connection already: a refusal after that is of our identity.
    var authed = false
    val search = reconciledFrom?.search
    var withSearch = search != null && !SearchQuery.parse(search).hasText
    var drops = 0
    var silences = 0
    var answered = false
    // A batch on its own still pauses and gives up the same way; it just learns alone.
    val pacing = pace ?: DownloadPace()
    val batchIdleMs = if (idleTimeoutMs > 0) idleTimeoutMs else DEFAULT_DOWNLOAD_IDLE_MS

    while (true) {
        val before = collected.size
        var authMark = 0
        val filter =
            when {
                widened -> Filter(ids = missing, authors = reconciledFrom?.authors, kinds = reconciledFrom?.kinds, tags = reconciledFrom?.tags, tagsAll = reconciledFrom?.tagsAll, search = search.takeIf { withSearch })
                else -> Filter(ids = missing, kinds = reconciledFrom?.kinds, search = search.takeIf { withSearch })
            }
        if (pacing.gaveUp) break
        val end =
            pacing.turn {
                // Read once it is our turn: a reconnect while we waited starts the count over.
                authMark = authSuccessMark(relay)
                fetchByIdsRound(relay, filter, batchIdleMs, pending, seen, collected)
            }

        suspend fun signedIn(): Boolean {
            if (authed) return false
            authed = awaitAuthOutcome(relay, authMark, settleMs = batchIdleMs) == AuthOutcome.AUTHENTICATED
            return authed
        }

        Log.d("negentropySync") { "${relay.url} asked for ${missing.size} ids, got ${collected.size - before}: $end" }
        when (end) {
            RoundEnd.EOSE -> {
                if (collected.size == before) {
                    answered = true
                    break
                }
            }

            RoundEnd.EOSE_AUTH_HINT -> {
                if (collected.size == before && !signedIn()) break
            }

            RoundEnd.AUTH_REQUIRED -> {
                if (search != null && !withSearch) {
                    withSearch = true
                } else if (!signedIn()) {
                    break
                }
            }

            RoundEnd.DROPPED -> {
                // The next connection starts signed out.
                authed = false
                if (++drops > MAX_DOWNLOAD_DROPS) break
                pacing.pauseAfterDrop(drops)
            }

            RoundEnd.CLOSED, RoundEnd.CLOSED_ASKING_LOGIN -> {
                if (search != null && !withSearch) {
                    withSearch = true
                } else if (end == RoundEnd.CLOSED_ASKING_LOGIN && signedIn()) {
                    // Asked again, signed in.
                } else if (!widened && reconciledFrom.narrowsBeyondKinds()) {
                    widened = true
                } else {
                    pacing.stopOverlapping()
                    if (++drops > MAX_DOWNLOAD_DROPS) break
                    pacing.pauseAfterDrop(drops)
                }
            }

            RoundEnd.IDLE -> {
                if (++silences > MAX_DOWNLOAD_SILENCES) break
            }
        }
        if (collected.size >= batch.size) break
        missing = missing.filter { it !in seen }
        if (missing.isEmpty()) break
    }
    val unanswered = if (answered) emptyList() else batch.filter { it !in seen }
    pacing.batchEnded(answered = unanswered.isEmpty() || collected.isNotEmpty())
    return ByIdAnswer(collected, unanswered)
}

private fun Filter?.narrowsBeyondKinds() = this != null && (authors != null || tags != null || tagsAll != null)

/**
 * Shared by the [fetchByIds] batches of one sync against one connection: they run side by
 * side until the relay drops the connection under them, refuses one or goes silent on one. From
 * then on they run one at a time, once the ones already running have ended.
 * After [MAX_FAILED_ROUNDS] rounds in a row, across batches, dropped or went silent with no
 * answered round between them, it gives up: a relay that refuses the connection (an HTTP 503
 * at the upgrade puts it in backoff for minutes) would otherwise cost every queued batch a
 * full idle window, one after another. The rounds one drop or one crowd fails together count as
 * one, or a socket dying under many batches would end the sync with none of them asked again.
 * It gives up too after [MAX_UNANSWERED_BATCHES] batches in a row were asked for every way
 * [fetchByIds] has and brought nothing: a relay refusing every `REQ` answers each, promptly.
 *
 * @param pause how a dropped round waits before it is asked again, given the milliseconds;
 *   a test passes one that returns at once.
 */
@OptIn(ExperimentalAtomicApi::class)
class DownloadPace(
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    @Volatile
    private var oneAtATime = false

    @Volatile
    private var exhausted = false

    private val failedInARow = AtomicInt(0)
    private val unansweredInARow = AtomicInt(0)
    private val mutex = Mutex()

    /** False once the relay dropped the connection under overlapping downloads, or refused or ignored one. */
    val overlapping: Boolean get() = !oneAtATime

    /** True once too many rounds in a row failed; later rounds are not asked. */
    val gaveUp: Boolean get() = exhausted

    /** 1 once rounds failed side by side: they count as one failure. */
    private val crowdFailed = AtomicInt(0)

    /** Rounds running side by side: a turn taken alone waits for them, or a re-ask meets the crowd that got it refused. */
    private val sideBySide = MutableStateFlow(0)

    /** Runs [round], beside the others or alone, and learns from how it ended. */
    internal suspend fun turn(round: suspend () -> RoundEnd): RoundEnd {
        if (!oneAtATime) {
            sideBySide.update { it + 1 }
            try {
                if (!oneAtATime) return round().also { record(it, alone = false) }
            } finally {
                sideBySide.update { it - 1 }
            }
        }
        return mutex.withLock {
            sideBySide.first { it == 0 }
            round().also { record(it, alone = true) }
        }
    }

    internal suspend fun pauseAfterDrop(drops: Int) = pause(DROP_PAUSE_MS * drops)

    private fun record(
        end: RoundEnd,
        alone: Boolean,
    ) {
        when (end) {
            RoundEnd.DROPPED, RoundEnd.IDLE -> {
                // Of the rounds that failed side by side, the first counts for all.
                val counts = alone || crowdFailed.compareAndSet(0, 1)
                oneAtATime = true
                if (counts && failedInARow.incrementAndFetch() >= MAX_FAILED_ROUNDS) exhausted = true
            }

            else -> {
                failedInARow.store(0)
            }
        }
    }

    /** The relay refused a round: the next ones run one at a time. */
    internal fun stopOverlapping() {
        oneAtATime = true
    }

    /** A batch is through with its asks; [answered] when the relay served any of it, or said it had nothing. */
    internal fun batchEnded(answered: Boolean) {
        if (answered) {
            unansweredInARow.store(0)
        } else if (unansweredInARow.incrementAndFetch() >= MAX_UNANSWERED_BATCHES) {
            exhausted = true
        }
    }
}

internal enum class RoundEnd {
    EOSE,

    /** An `EOSE` whose NIP-67 hint says a signed-in reader may be served more. */
    EOSE_AUTH_HINT,
    AUTH_REQUIRED,
    CLOSED,

    /** A `CLOSED` asking for a login in the relay's own words, which may be read wrong: a plain [CLOSED] if no login follows. */
    CLOSED_ASKING_LOGIN,
    DROPPED,
    IDLE,
}

/**
 * One `REQ` of [fetchByIds]: adds what arrives to [collected] and says how the relay
 * ended it. [batchIdleMs] is always finite, even when the caller disabled the
 * whole-sync watchdog: each event resets the clock, so a batch that keeps streaming
 * is never cut off, but one that stalls (relay stops mid-flight) unblocks instead of
 * hanging a worker.
 */
private suspend fun INostrClient.fetchByIdsRound(
    relay: NormalizedRelayUrl,
    filter: Filter,
    batchIdleMs: Long,
    pending: Set<HexKey>,
    seen: HashSet<HexKey>,
    collected: ArrayList<Event>,
): RoundEnd {
    val subId = newSubId()
    // The first end is the round's: a relay that sends `EOSE` and then `CLOSED` has answered.
    val done = Channel<RoundEnd>(1)
    val clock = IdleClock()

    val listener =
        object : SubscriptionListener {
            override suspend fun onEvent(
                event: Event,
                isLive: Boolean,
                relay: NormalizedRelayUrl,
                forFilters: List<Filter>?,
            ) {
                clock.bump()
                if (event.id in pending && seen.add(event.id)) collected.add(event)
            }

            override fun onEose(
                relay: NormalizedRelayUrl,
                forFilters: List<Filter>?,
            ) = onEose(relay, forFilters, null)

            override fun onEose(
                relay: NormalizedRelayUrl,
                forFilters: List<Filter>?,
                hints: List<String>?,
            ) {
                done.trySend(if (hints?.contains(EoseMessage.HINT_AUTH) == true) RoundEnd.EOSE_AUTH_HINT else RoundEnd.EOSE)
            }

            override fun onClosed(
                message: String,
                relay: NormalizedRelayUrl,
                forFilters: List<Filter>?,
            ) {
                Log.d("negentropySync") { "${relay.url} closed a ${filter.ids?.size}-id download: $message" }
                done.trySend(
                    when {
                        MachineReadablePrefix.parse(message) == MachineReadablePrefix.AUTH_REQUIRED -> RoundEnd.AUTH_REQUIRED
                        MachineReadablePrefix.asksForLogin(message) -> RoundEnd.CLOSED_ASKING_LOGIN
                        else -> RoundEnd.CLOSED
                    },
                )
            }

            override fun onCannotConnect(
                relay: NormalizedRelayUrl,
                message: String,
                forFilters: List<Filter>?,
            ) {
                Log.d("negentropySync") { "${relay.url} dropped a ${filter.ids?.size}-id download: $message" }
                done.trySend(RoundEnd.DROPPED)
            }
        }

    try {
        subscribe(subId, mapOf(relay to listOf(filter)), listener)
        return done.receiveWithinIdle(clock, batchIdleMs) ?: RoundEnd.IDLE
    } finally {
        unsubscribe(subId)
        done.close()
    }
}

/** Times one [fetchByIds] batch is re-asked after the relay dropped the connection under it or closed it. */
private const val MAX_DOWNLOAD_DROPS = 3

/** Times one [fetchByIds] batch is re-asked after the relay went silent on it; each costs a full idle window. */
private const val MAX_DOWNLOAD_SILENCES = 1

/** Pause before re-asking a dropped batch, times the drops so far. */
private const val DROP_PAUSE_MS = 1_000L

/** Download rounds in a row, across a sync's batches, that may drop or go silent before it gives up. */
private const val MAX_FAILED_ROUNDS = 6

/** Batches in a row, across a sync, that may go unanswered to their last ask before it gives up. */
private const val MAX_UNANSWERED_BATCHES = 3
