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
package com.vitorpamplona.quartz.concord.cord04Roles.nicknames

import com.vitorpamplona.quartz.concord.cord02Community.Guestbook
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeout
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** The Nickname rumor that stands for a member (CORD-04 §10): what it says, who set it, and when. */
data class ConcordNickname(
    val target: HexKey,
    val nickname: String,
    val author: HexKey,
    val ms: Long,
    val rumorId: HexKey,
)

/**
 * Folds Concord Nicknames (kind 3315, CORD-04 §10). Per target, the newest Nickname by its time to
 * the millisecond decides among those whose signers the Roster, as it stands, lets name the target,
 * the lower rumor id breaking a tie; one dated past the Guestbook's one-hour horizon, a banned
 * signer's, and one with a control character are dropped; `""` clears. While a member's Timeout
 * runs, their own Nicknames name nobody.
 */
object ConcordNicknames {
    /**
     * Format characters that let one name pass for another (direction controls and invisible
     * spacers), which [displayNickname] strips; ZWJ and ZWNJ stay, for emoji and scripts.
     */
    private val SPOOFING_FORMAT = Regex("[\\u061C\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]")

    private fun hasControl(text: String): Boolean = text.any { it.category == CharCategory.CONTROL }

    /** The number of Unicode scalar values in [text]. */
    private fun scalarCount(text: String): Int {
        var n = 0
        var i = 0
        while (i < text.length) {
            i += if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            n++
        }
        return n
    }

    /** [text] cut to its first [max] Unicode scalar values. */
    private fun cutScalars(
        text: String,
        max: Int,
    ): String {
        var n = 0
        var i = 0
        while (i < text.length && n < max) {
            i += if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            n++
        }
        return text.substring(0, i)
    }

    /** A Nickname as a reader takes it: null with a control character (dropped), else cut to 32 scalar values. */
    fun readNickname(content: String): String? = if (hasControl(content)) null else cutScalars(content, ConcordNicknameEvent.MAX_LENGTH)

    /** A writer's Nickname, trimmed, or null when it is past 32 scalar values or holds a control character. */
    fun cleanNickname(nickname: String): String? {
        val trimmed = nickname.trim()
        if (hasControl(trimmed) || scalarCount(trimmed) > ConcordNicknameEvent.MAX_LENGTH) return null
        return trimmed
    }

    /**
     * A Nickname as shown: without spoofing format characters and trimmed, or `""` when nothing is
     * left. Display only: the fold keeps what was signed.
     */
    fun displayNickname(nickname: String): String = nickname.replace(SPOOFING_FORMAT, "").trim()

    /**
     * Whether [author] may name [target] against [authority] (CORD-04 §10). Their own takes
     * `CHANGE_NICKNAME` (`@everyone`'s counts; on a legacy Roster, or before anything is folded,
     * every member may name themselves); someone else's takes `MANAGE_NICKNAMES`, a strict outrank
     * (nobody names the owner but the owner) and a synced `vac`. A banned signer names nobody.
     */
    fun mayName(
        authority: AuthorityResolver?,
        author: HexKey,
        target: HexKey,
        event: ConcordNicknameEvent,
    ): Boolean {
        val a = author.lowercase()
        val t = target.lowercase()
        if (authority == null) return a == t
        if (authority.isBanned(a)) return false
        if (a == t) return authority.rankedRoster() == null || authority.hasPermission(a, ConcordPermissions.CHANGE_NICKNAME)
        return authority.canActOn(a, t, ConcordPermissions.MANAGE_NICKNAMES) && authority.citationSatisfied(a, event.citation())
    }

    /**
     * [winners] over Guestbook rumors of any kind, judged against [authority]: only the
     * [ConcordNicknameEvent]s among [rumors] count, and [timeouts] (a [com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeouts]
     * fold) silences a timed-out member's own.
     */
    fun fold(
        rumors: Collection<Event>,
        nowMs: Long,
        authority: AuthorityResolver?,
        timeouts: Map<HexKey, ConcordTimeout> = emptyMap(),
    ): Map<HexKey, ConcordNickname> =
        winners(rumors.filterIsInstance<ConcordNicknameEvent>(), nowMs, timeouts, authority?.bannedMembers().orEmpty()) { author, target, ev ->
            mayName(authority, author, target, ev)
        }

    /**
     * Each target's standing Nickname (lowercase target), a cleared one absent. [mayName] judges
     * each signer against the target; [banned] signers are dropped first.
     */
    fun winners(
        nicknames: Collection<ConcordNicknameEvent>,
        nowMs: Long,
        timeouts: Map<HexKey, ConcordTimeout> = emptyMap(),
        banned: Set<HexKey> = emptySet(),
        mayName: (author: HexKey, target: HexKey, event: ConcordNicknameEvent) -> Boolean,
    ): Map<HexKey, ConcordNickname> {
        val nowSecs = nowMs / 1000
        val best = HashMap<HexKey, ConcordNickname>()
        for (ev in nicknames) {
            val ms = ev.orderingMs() ?: continue
            if (ms > nowMs + Guestbook.MAX_FUTURE_MS) continue
            val author = ev.pubKey.lowercase()
            if (author in banned) continue
            val target = ev.target() ?: continue
            val nick = ev.nickname() ?: continue
            if (target == author && timeouts[target]?.isRunning(nowSecs) == true) continue
            if (!mayName(author, target, ev)) continue
            val prev = best[target]
            if (prev != null && (ms < prev.ms || (ms == prev.ms && ev.id >= prev.rumorId))) continue
            best[target] = ConcordNickname(target, nick, author, ms, ev.id)
        }
        return best.filterValues { it.nickname.isNotEmpty() }
    }

    /** [winners] as the names to show (CORD-04 §10): [displayNickname] of each, dropping any left empty. */
    fun displayNames(winners: Map<HexKey, ConcordNickname>): Map<HexKey, String> {
        val out = HashMap<HexKey, String>()
        for ((pk, v) in winners) {
            val shown = displayNickname(v.nickname)
            if (shown.isNotEmpty()) out[pk] = shown
        }
        return out
    }
}
