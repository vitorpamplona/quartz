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
package com.vitorpamplona.quartz.concord.cord02Community

import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitation
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordJson
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.control.tags.VacTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * A membership motion on the Guestbook Plane: the self-signed Join and Leave verbs of kind 3306,
 * and an authorized [KICK] (kind 3309), which is never a 3306 verb.
 */
enum class GuestbookAction(
    val wire: String,
) {
    JOIN("join"),
    LEAVE("leave"),

    /** An authorized Kick (kind 3309): the target is departed, and asked to leave (CORD-04 §6). */
    KICK("kick"),
    ;

    companion object {
        /** The kind-3306 verb [wire] names — only `join` and `leave` ride that kind. */
        fun of(wire: String) =
            when (wire) {
                JOIN.wire -> JOIN
                LEAVE.wire -> LEAVE
                else -> null
            }
    }
}

/**
 * A parsed Guestbook motion: whose state it sets ([member] — the target, for a Kick), what
 * ([action]), who signed it ([author] — the member themself for a Join/Leave, the kicker for a
 * Kick), and invite attribution (Joins only). [ms] is the CORD-02 §4 ordering basis
 * (`created_at * 1000 + ms`) and [rumorId] the equal-time tiebreak; [citation] is a Kick's `vac`.
 */
class GuestbookEntry(
    val member: HexKey,
    val action: GuestbookAction,
    val createdAt: Long,
    val inviteCreator: HexKey?,
    val inviteLabel: String?,
    val author: HexKey = member,
    val ms: Long = createdAt * 1000,
    val rumorId: HexKey = "",
    val citation: AuthorityCitation? = null,
    /**
     * Set when this entry is one member of a Guestbook **snapshot** (kind 3312, CORD-02 §5): the
     * snapshot's id. Such an entry is the refounder's secondhand attestation, a [GuestbookAction.JOIN]
     * seeded at the snapshot's time, which [Guestbook.coalesce] honors only from the epoch's minter
     * and lets any firsthand entry at or after its time supersede.
     */
    val snapshotId: String? = null,
) {
    @Deprecated("Use the primary constructor. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    constructor(
        member: HexKey,
        action: GuestbookAction,
        createdAt: Long,
        inviteCreator: HexKey?,
        inviteLabel: String?,
        author: HexKey = member,
        ms: Long = createdAt * 1000,
        rumorId: HexKey = "",
        citation: AuthorityCitation? = null,
    ) : this(member, action, createdAt, inviteCreator, inviteLabel, author, ms, rumorId, citation, null)

    /** True for a snapshot seed ([snapshotId]), false for a member's own word or an authorized Kick. */
    val fromSnapshot: Boolean get() = snapshotId != null
}

/**
 * The Guestbook Plane (CORD-02): self-signed Joins and Leaves plus authorized
 * Kicks that track membership motion. It is **off-consensus** — nothing in the
 * Control or Chat planes depends on it — so it is best-effort presence, not
 * authority.
 *
 * Rumor builders here are unsigned; seal + wrap them onto the community's
 * Guestbook plane with
 * [com.vitorpamplona.quartz.concord.envelope.ConcordStreamEnvelope].
 */
object Guestbook {
    /** Guestbook rumor kinds (CORD-02): self-signed join/leave and authorized kick. */
    const val KIND_JOIN_LEAVE = 3306
    const val KIND_KICK = 3309

    /** A Guestbook snapshot (CORD-02 §5): the refounder's list of present members, seeding a new epoch. */
    const val KIND_SNAPSHOT = 3312

    /** A snapshot chunks at this many members per event, every chunk sharing one id and one timestamp. */
    const val SNAPSHOT_CHUNK = 400

    const val TAG_SNAP = "snap"

    const val TAG_MS = "ms"
    const val TAG_INVITE = "invite"
    const val TAG_P = "p"

    /** An entry dated further than this ahead of the receiver's clock is dropped outright (CORD-02 §5). */
    const val MAX_FUTURE_MS = 60 * 60 * 1000L

    /** A self-signed join (kind 3306), optionally attributing the invite used. */
    fun join(
        memberPubKey: HexKey,
        createdAt: Long,
        subMs: Int? = null,
        inviteCreator: HexKey? = null,
        inviteLabel: String? = null,
    ): Event = motion(memberPubKey, GuestbookAction.JOIN, createdAt, subMs, inviteCreator, inviteLabel)

    /** A self-signed leave (kind 3306). */
    fun leave(
        memberPubKey: HexKey,
        createdAt: Long,
        subMs: Int? = null,
    ): Event = motion(memberPubKey, GuestbookAction.LEAVE, createdAt, subMs, null, null)

    private fun motion(
        memberPubKey: HexKey,
        action: GuestbookAction,
        createdAt: Long,
        subMs: Int?,
        inviteCreator: HexKey?,
        inviteLabel: String?,
    ): Event {
        val tags = ArrayList<Array<String>>(2)
        if (subMs != null) tags.add(arrayOf(TAG_MS, subMs.toString()))
        if (inviteCreator != null) {
            // CORD-02 §5: always three elements, "" when unlabelled (Armada reads no shorter tag).
            tags.add(arrayOf(TAG_INVITE, inviteCreator, inviteLabel ?: ""))
        }
        return RumorAssembler.assembleRumor(memberPubKey, createdAt, KIND_JOIN_LEAVE, tags.toTypedArray(), action.wire)
    }

    /**
     * An authorized Kick (kind 3309) directing [target] to leave, citing the Grant the actor acts
     * under ([citation], the `vac` — null only for the owner, who cites nothing). Tags in the
     * examples' order: `ms`, `p`, `vac`. A Kick is only honored by clients when its signer holds
     * [ConcordPermissions.KICK] (or BAN) and strictly outranks the target ([canKick]) — a Kick
     * from a holder of neither is dropped (CORD-04 §6).
     */
    fun kick(
        actorPubKey: HexKey,
        target: HexKey,
        createdAt: Long,
        subMs: Int = MsTag.remainderFor(createdAt),
        citation: AuthorityCitation? = null,
    ): Event {
        val tags = ArrayList<Array<String>>(3)
        tags.add(MsTag.assemble(subMs))
        tags.add(arrayOf(TAG_P, target))
        if (citation != null) tags.add(VacTag.assemble(citation))
        return RumorAssembler.assembleRumor(actorPubKey, createdAt, KIND_KICK, tags.toTypedArray(), "")
    }

    /**
     * Parses a Guestbook Join/Leave (kind 3306) or Kick (kind 3309), or null if it is neither or is
     * malformed: an unknown verb, a Kick naming no valid 64-hex target, or a malformed/duplicated
     * `ms` tag (dropped, never interpreted — CORD-02 §5).
     */
    fun parse(rumor: Event): GuestbookEntry? {
        val ms = MsTag.orderingMs(rumor.createdAt, rumor.tags)
        when (rumor.kind) {
            KIND_JOIN_LEAVE -> {
                val action = GuestbookAction.of(rumor.content) ?: return null
                if (ms == null) return null
                val invite = if (action == GuestbookAction.JOIN) rumor.tags.firstOrNull { it.size >= 2 && it[0] == TAG_INVITE } else null
                return GuestbookEntry(
                    member = rumor.pubKey,
                    action = action,
                    createdAt = rumor.createdAt,
                    inviteCreator = invite?.getOrNull(1),
                    inviteLabel = invite?.getOrNull(2)?.takeIf { it.isNotEmpty() },
                    author = rumor.pubKey,
                    ms = ms,
                    rumorId = rumor.id,
                )
            }

            KIND_KICK -> {
                val target = kickTarget(rumor)?.lowercase()?.takeIf { it.isValid() } ?: return null
                if (ms == null) return null
                return GuestbookEntry(
                    member = target,
                    action = GuestbookAction.KICK,
                    createdAt = rumor.createdAt,
                    inviteCreator = null,
                    inviteLabel = null,
                    author = rumor.pubKey,
                    ms = ms,
                    rumorId = rumor.id,
                    citation = rumor.tags.firstOrNull { VacTag.isTag(it) }?.let { VacTag.parse(it) },
                )
            }

            else -> {
                return null
            }
        }
    }

    /**
     * The snapshot rumors (kind 3312, CORD-02 §5) [refounderPubKey] writes into a new epoch's
     * Guestbook as the final, non-gating step of a Refounding: [members] (present members only, the
     * removed already subtracted), [SNAPSHOT_CHUNK] per event, every chunk carrying one [snapshotId]
     * (hex), one `created_at` and one `ms`, with `i` and `n` 1-based. An empty list still writes one
     * empty chunk, so a reader sees the epoch was seeded with nobody.
     */
    fun snapshot(
        refounderPubKey: HexKey,
        members: Collection<HexKey>,
        snapshotId: String,
        createdAt: Long,
        subMs: Int = MsTag.remainderFor(createdAt),
    ): List<Event> {
        val sorted = members.map { it.lowercase() }.distinct().sorted()
        val chunks = if (sorted.isEmpty()) listOf(emptyList()) else sorted.chunked(SNAPSHOT_CHUNK)
        val n = chunks.size
        return chunks.mapIndexed { i, chunk ->
            val content = JsonArray(chunk.map { JsonPrimitive(it) }).toString()
            val tags = arrayOf(arrayOf(TAG_SNAP, snapshotId, (i + 1).toString(), n.toString()), MsTag.assemble(subMs))
            RumorAssembler.assembleRumor(refounderPubKey, createdAt, KIND_SNAPSHOT, tags, content)
        }
    }

    /** A snapshot chunk's `["snap", id, i, n]`, or null when it is missing, repeated or malformed (`1 <= i <= n`). */
    fun snapTagOf(rumor: Event): Triple<String, Int, Int>? {
        val snaps = rumor.tags.filter { it.isNotEmpty() && it[0] == TAG_SNAP }
        if (snaps.size != 1) return null
        val t = snaps[0]
        if (t.size < 4 || t[1].isEmpty()) return null
        val i = t[2].toIntOrNull() ?: return null
        val n = t[3].toIntOrNull() ?: return null
        if (i < 1 || n < 1 || i > n) return null
        return Triple(t[1], i, n)
    }

    /**
     * Every Guestbook entry [rumor] carries: the one motion [parse] reads, or, for a snapshot chunk
     * (kind 3312), one seeded [GuestbookAction.JOIN] per listed member, each authored by the
     * refounder at the chunk's time and marked with its [GuestbookEntry.snapshotId]. A chunk whose
     * content isn't a JSON array of public keys, or whose `snap` tag is malformed, yields nothing.
     */
    fun parseAll(rumor: Event): List<GuestbookEntry> {
        if (rumor.kind != KIND_SNAPSHOT) return listOfNotNull(parse(rumor))
        val ms = MsTag.orderingMs(rumor.createdAt, rumor.tags) ?: return emptyList()
        val (snapId, _, _) = snapTagOf(rumor) ?: return emptyList()
        val array =
            try {
                ConcordJson.instance.parseToJsonElement(rumor.content) as? JsonArray
            } catch (_: Exception) {
                null
            } ?: return emptyList()
        return array
            .mapNotNull {
                (it as? JsonPrimitive)
                    ?.takeIf { p -> p.isString }
                    ?.content
                    ?.lowercase()
                    ?.takeIf { pk -> pk.isValid() }
            }.distinct()
            .map {
                GuestbookEntry(
                    member = it,
                    action = GuestbookAction.JOIN,
                    createdAt = rumor.createdAt,
                    inviteCreator = null,
                    inviteLabel = null,
                    author = rumor.pubKey,
                    ms = ms,
                    rumorId = rumor.id,
                    snapshotId = snapId,
                )
            }
    }

    /** The kick target's pubkey from a kind-3309 rumor, or null. */
    fun kickTarget(rumor: Event): HexKey? = if (rumor.kind == KIND_KICK) rumor.tags.firstTagValue(TAG_P) else null

    /**
     * Whether the Kick [entry] is honored against the folded [authority] (CORD-04 §5/§6): its
     * author holds [ConcordPermissions.KICK] or [ConcordPermissions.BAN], is not banned, and
     * strictly outranks the target (the owner is never a valid target), judged against the
     * **current** roster — and its `vac` is synced (block-until-synced: a citation we cannot yet
     * match parks the Kick, here drops it until a later fold).
     */
    fun canKick(
        authority: AuthorityResolver,
        entry: GuestbookEntry,
    ): Boolean =
        entry.action == GuestbookAction.KICK &&
            // A Kick from a BAN holder is honored as one from a KICK holder: lifting a Ban writes the
            // departure as a Kick (CORD-04 §6).
            (
                authority.canActOn(entry.author, entry.member, ConcordPermissions.KICK) ||
                    authority.canActOn(entry.author, entry.member, ConcordPermissions.BAN)
            ) &&
            authority.citationSatisfied(entry.author, entry.citation)

    /**
     * True when [next] supersedes [prev]: later on the ms basis; on a tie a member's own word or an
     * authorized Kick beats a snapshot seed, then the lower rumor id wins (CORD-02 §5).
     */
    private fun supersedes(
        prev: GuestbookEntry?,
        next: GuestbookEntry,
    ): Boolean {
        if (prev == null) return true
        if (next.ms != prev.ms) return next.ms > prev.ms
        if (prev.fromSnapshot != next.fromSnapshot) return prev.fromSnapshot
        return next.rumorId < prev.rumorId
    }

    /**
     * The one snapshot of an epoch's Guestbook a reader honors (CORD-02 §5), as `(author, snapshot
     * id)`: a reader holding only this epoch, as a joiner (and amy) does, can't learn who minted it,
     * so it takes the earliest snapshot from an npub [mayRotate] lets rotate the base (the owner or a
     * `BAN` holder, CORD-06), the lower npub, then the lower snapshot id, breaking a tie. Null when no
     * snapshot qualifies. Entries past the clock horizon and a [banned] author's are not considered.
     */
    fun honoredSnapshot(
        entries: Collection<GuestbookEntry>,
        nowMs: Long,
        mayRotate: (HexKey) -> Boolean,
        banned: Set<HexKey> = emptySet(),
    ): Pair<HexKey, String>? {
        var best: GuestbookEntry? = null
        for (e in entries) {
            val id = e.snapshotId ?: continue
            if (e.ms > nowMs + MAX_FUTURE_MS) continue
            val author = e.author.lowercase()
            if (author in banned || !mayRotate(author)) continue
            val b = best
            if (b == null ||
                e.ms < b.ms ||
                (e.ms == b.ms && (author < b.author.lowercase() || (author == b.author.lowercase() && id < b.snapshotId!!)))
            ) {
                best = e
            }
        }
        return best?.let { it.author.lowercase() to it.snapshotId!! }
    }

    /**
     * Coalesces [entries] flat (CORD-02 §5): one final state per npub (lowercase), where their
     * latest Join, Leave or honored Kick wins — later ms, ties to the lower rumor id.
     *  - an entry more than [MAX_FUTURE_MS] ahead of [nowMs] is dropped;
     *  - a [banned] author's entries, Kicks included, are dropped (CORD-04 §4);
     *  - a Kick counts only when [canKick] honors it (a Kick from a holder of neither KICK nor BAN is dropped).
     */
    fun coalesce(
        entries: Collection<GuestbookEntry>,
        nowMs: Long,
        canKick: (GuestbookEntry) -> Boolean,
        banned: Set<HexKey> = emptySet(),
    ): Map<HexKey, GuestbookEntry> = coalesce(entries, nowMs, canKick, banned) { false }

    /**
     * [coalesce] with Guestbook snapshots (kind 3312, CORD-02 §5): only the [honoredSnapshot] among
     * those whose author [mayRotate] seeds anyone, each listed member a Join at the snapshot's time
     * that their own entry (or an authorized Kick) at or after it supersedes. Every other snapshot
     * is ignored.
     */
    fun coalesce(
        entries: Collection<GuestbookEntry>,
        nowMs: Long,
        canKick: (GuestbookEntry) -> Boolean,
        banned: Set<HexKey>,
        mayRotate: (HexKey) -> Boolean,
    ): Map<HexKey, GuestbookEntry> {
        val honored = honoredSnapshot(entries, nowMs, mayRotate, banned)
        val out = HashMap<HexKey, GuestbookEntry>()
        for (entry in entries) {
            if (entry.ms > nowMs + MAX_FUTURE_MS) continue
            if (entry.author.lowercase() in banned) continue
            if (entry.fromSnapshot && (honored == null || entry.author.lowercase() != honored.first || entry.snapshotId != honored.second)) continue
            if (entry.action == GuestbookAction.KICK && !canKick(entry)) continue
            val key = entry.member.lowercase()
            if (supersedes(out[key], entry)) out[key] = entry
        }
        return out
    }

    /** Whether [author] may have minted an epoch's snapshot by [authority]'s fold: the owner, or an unbanned `BAN` holder (CORD-06). */
    fun mayRotate(
        authority: AuthorityResolver,
        author: HexKey,
    ): Boolean = authority.isOwner(author) || (!authority.isBanned(author) && authority.hasPermission(author, ConcordPermissions.BAN))

    /** [coalesce] with Kicks judged by [canKick] against [authority], and its banlist applied. */
    fun coalesce(
        entries: Collection<GuestbookEntry>,
        nowMs: Long,
        authority: AuthorityResolver?,
    ): Map<HexKey, GuestbookEntry> =
        coalesce(
            entries,
            nowMs,
            canKick = { authority != null && canKick(authority, it) },
            banned = authority?.bannedMembers().orEmpty(),
            mayRotate = { authority != null && mayRotate(authority, it) },
        )
}
