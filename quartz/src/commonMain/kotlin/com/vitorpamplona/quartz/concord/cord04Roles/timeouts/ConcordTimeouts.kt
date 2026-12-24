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
package com.vitorpamplona.quartz.concord.cord04Roles.timeouts

import com.vitorpamplona.quartz.concord.cord02Community.Guestbook
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * The Timeout deciding [target]'s standing (CORD-04 §8), signed by [author]. Its window runs from
 * [fromSecs] (the rumor's own time in whole seconds, inclusive) to [untilSecs] (exclusive, already
 * capped at 28 days); one whose [untilSecs] has passed is a lift. [ms] and [rumorId] order it among
 * its peers.
 */
data class ConcordTimeout(
    val target: HexKey,
    val author: HexKey,
    val fromSecs: Long,
    val untilSecs: Long,
    val ms: Long,
    val rumorId: HexKey,
) {
    /** True while the silence runs at [nowSecs]: `until` is still in the future. */
    fun isRunning(nowSecs: Long): Boolean = untilSecs > nowSecs

    /**
     * True when a post dated (or newest-edited) at [atSecs] falls inside the window of a Timeout still
     * running at [nowSecs], so readers collapse it (CORD-04 §8).
     */
    fun covers(
        atSecs: Long,
        nowSecs: Long,
    ): Boolean = isRunning(nowSecs) && atSecs >= fromSecs && atSecs < untilSecs
}

/**
 * Folds Concord Timeouts (kind 3314, CORD-04 §8). Per target, the newest Timeout by its time to the
 * millisecond decides among those whose signers the Roster, as it stands, lets time the target out,
 * the lower rumor id breaking a tie. One dated past the Guestbook's one-hour horizon is dropped, as
 * are a banned signer's, one naming the owner, and one whose `p`, `until` or `ms` is missing,
 * repeated or malformed.
 */
object ConcordTimeouts {
    /**
     * Whether [author] may time [target] out against [authority] (CORD-04 §8): unbanned, holding
     * `MODERATE_MEMBERS` server-wide, strictly outranking [target] (never the owner), with its `vac`
     * synced. Null [authority] (nothing folded yet) lets nobody.
     */
    fun mayTimeout(
        authority: AuthorityResolver?,
        author: HexKey,
        target: HexKey,
        event: ConcordTimeoutEvent,
    ): Boolean =
        authority != null &&
            authority.canActOn(author, target, ConcordPermissions.MODERATE_MEMBERS) &&
            authority.citationSatisfied(author, event.citation())

    /** [fold] over Guestbook rumors of any kind: only the [ConcordTimeoutEvent]s among [rumors] count. */
    fun fold(
        rumors: Collection<Event>,
        nowMs: Long,
        authority: AuthorityResolver?,
    ): Map<HexKey, ConcordTimeout> =
        fold(rumors.filterIsInstance<ConcordTimeoutEvent>(), nowMs, authority?.bannedMembers().orEmpty()) { author, target, ev ->
            mayTimeout(authority, author, target, ev)
        }

    /**
     * Each target's deciding Timeout (running or a lift), keyed by lowercase target. [mayTimeout]
     * judges each signer against the target; [banned] signers are dropped first.
     */
    fun fold(
        timeouts: Collection<ConcordTimeoutEvent>,
        nowMs: Long,
        banned: Set<HexKey> = emptySet(),
        mayTimeout: (author: HexKey, target: HexKey, event: ConcordTimeoutEvent) -> Boolean,
    ): Map<HexKey, ConcordTimeout> {
        val out = HashMap<HexKey, ConcordTimeout>()
        for (ev in timeouts) {
            val ms = ev.orderingMs() ?: continue
            if (ms > nowMs + Guestbook.MAX_FUTURE_MS) continue
            val author = ev.pubKey.lowercase()
            if (author in banned) continue
            val target = ev.target() ?: continue
            val until = ev.effectiveUntil() ?: continue
            if (!mayTimeout(author, target, ev)) continue
            val prev = out[target]
            if (prev != null && (ms < prev.ms || (ms == prev.ms && ev.id >= prev.rumorId))) continue
            out[target] = ConcordTimeout(target, author, ev.createdAt, until, ms, ev.id)
        }
        return out
    }

    /** The members whose Timeout is still running at [nowSecs], from a [fold]. */
    fun running(
        folded: Map<HexKey, ConcordTimeout>,
        nowSecs: Long,
    ): Map<HexKey, ConcordTimeout> = folded.filterValues { it.isRunning(nowSecs) }

    /**
     * The `created_at`/`ms` to date a new Timeout (or lift) of a target with: now, but strictly after
     * [newestMs] (the newest one that counts for them, null for none), so it outranks what it replaces
     * even when a co-moderator's clock runs ahead, and never past the Guestbook horizon. Returns the
     * ordering basis in milliseconds; split it with `/ 1000` and `% 1000`.
     */
    fun nextMs(
        newestMs: Long?,
        nowMs: Long,
    ): Long = maxOf(nowMs, minOf((newestMs ?: 0) + 1, nowMs + Guestbook.MAX_FUTURE_MS))
}
