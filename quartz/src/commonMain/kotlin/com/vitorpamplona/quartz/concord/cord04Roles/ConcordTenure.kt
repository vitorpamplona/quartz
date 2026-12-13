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
package com.vitorpamplona.quartz.concord.cord04Roles

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Writing a Tenure (CORD-04 §9): what a member's reduction (a strip, a Kick, a ban) seals so the
 * decisions they made while they held authority keep standing for every reader.
 *
 * [next] is the sealer's next Tenure of the member: their existing one with its entries pruned to
 * the heads still the member's, plus one entry at the member's standing just before the reduction
 * (the rank key of their highest Role, the union of their Roles' bits intersected with what the
 * sealer supports there) listing every standing Control head they authored, Roster and Banlist
 * heads first. Null when nothing is to be written: the member is the owner or the sealer, holds no
 * Role, authored nothing, the sealer can't seal there (doesn't outrank them, or holds no
 * `MANAGE_ROLES` above them), or an entry already present covers this one.
 */
object ConcordTenure {
    /** The kinds a reduction stops honoring first: the Roster and the Banlist (CORD-04 §9 "What it lists"). */
    private val FIRST =
        setOf(
            ControlEntityKind.RANKED_ROLE,
            ControlEntityKind.GRANT,
            ControlEntityKind.TENURE,
            ControlEntityKind.BANLIST,
        )

    fun next(
        roster: RankedRosterFold,
        heads: Collection<ControlEdition>,
        owner: HexKey,
        sealer: HexKey,
        member: HexKey,
        existing: RankedRosterContent.Tenure?,
    ): String? {
        val m = member.lowercase()
        val s = sealer.lowercase()
        val o = owner.lowercase()
        // The owner needs none, and nobody seals themselves (readers ignore both).
        if (m == o || m == s) return null
        val roles = roster.rolesOf(m)
        val highest = roles.minByOrNull { it.position } ?: return null
        var bits = ConcordPermissions.NONE
        for (r in roles) bits = bits union r.permissions
        if (s != o) {
            // A rank strictly beneath the sealer's, and only bits the sealer holds above it.
            val sealerHighest = roster.highestPosition(s) ?: return null
            if (sealerHighest >= highest.position) return null
            val support = roster.permissionsAbove(s, highest.position)
            if (!support.has(ConcordPermissions.MANAGE_ROLES)) return null
            bits = bits and support
        }

        val authored = heads.filter { it.author.equals(m, ignoreCase = true) }
        val ordered = authored.filter { it.entityKind in FIRST } + authored.filter { it.entityKind !in FIRST }
        val listed = ordered.map { it.hashHex }.distinct().take(RankedRosterContent.MAX_TENURE_HEADS)
        if (listed.isEmpty()) return null

        // Older entries keep only the heads still the member's; an emptied one is dropped.
        val still = authored.mapTo(HashSet()) { it.hashHex }
        val kept =
            existing
                ?.takeIf { it.member.equals(m, ignoreCase = true) }
                ?.sealed
                ?.map { RankedRosterContent.TenureEntry(it.rank, it.permissions, it.heads.filter { h -> h in still }) }
                ?.filter { it.heads.isNotEmpty() }
                .orEmpty()
        if (kept.any { it.rank == highest.rank && it.permissions.hasAll(bits) && it.heads.containsAll(listed) }) return null

        val entries = ArrayList(kept + RankedRosterContent.TenureEntry(highest.rank, bits, listed))
        while (entries.size > RankedRosterContent.MAX_TENURE_ENTRIES) entries.removeAt(0)
        while (entries.size > 1 && entries.sumOf { it.heads.size } > RankedRosterContent.MAX_TENURE_HEADS) entries.removeAt(0)
        return content(m, entries)
    }

    /** A Tenure's content as CORD-04 §9 writes it: `{"member", "sealed": [{"rank", "permissions", "heads"}]}`. */
    fun content(
        member: HexKey,
        sealed: List<RankedRosterContent.TenureEntry>,
    ): String =
        JsonObject(
            mapOf(
                "member" to JsonPrimitive(member.lowercase()),
                "sealed" to
                    JsonArray(
                        sealed.map { e ->
                            JsonObject(
                                mapOf(
                                    "rank" to JsonPrimitive(e.rank),
                                    "permissions" to JsonPrimitive(e.permissions.toWire()),
                                    "heads" to JsonArray(e.heads.map { JsonPrimitive(it) }),
                                ),
                            )
                        },
                    ),
            ),
        ).toString()
}
