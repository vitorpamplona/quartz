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

import com.vitorpamplona.quartz.concord.cord02Community.GuestbookAction
import com.vitorpamplona.quartz.concord.cord02Community.GuestbookEntry
import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

/**
 * Lifting a Ban (CORD-04 §6): the Banlist says who is banned, never when they left, so whoever lifts
 * a Ban first writes the departure the Ban made, a Kick dated at the Ban ([bannedAt], `ms` `"0"`),
 * for a member whose standing Join predates it ([departureOwed]); then the Banlist edition.
 */
object ConcordBanLift {
    /**
     * The Ban's date for [member]: the `created_at` (seconds) of the newest admissible Banlist
     * edition naming them whose signer may ban them (the owner, or an unbanned `BAN` holder who
     * strictly outranks them), over every edition held, since an un-ban replaces the head. Null
     * when no such edition names them, or they are the owner.
     */
    fun bannedAt(
        editions: Collection<ControlEdition>,
        communityId: ByteArray,
        owner: HexKey,
        member: HexKey,
    ): Long? {
        val m = member.lowercase()
        if (m == owner.lowercase()) return null
        val eid = ConcordKeyDerivation.banlistCoordinate(communityId).toHexKey()
        val bound = ControlEdition.admissibleIn(editions, communityId)
        val authority = AuthorityResolver.resolve(bound, communityId, owner)
        var at: Long? = null
        for (e in bound) {
            if (e.entityKind != ControlEntityKind.BANLIST || e.entityIdHex != eid) continue
            val names = ConcordJson.decodeBanlist(e.content) ?: continue
            if (names.none { it.equals(m, ignoreCase = true) }) continue
            if (!authority.isOwner(e.author) && !authority.canActOn(e.author, m, ConcordPermissions.BAN)) continue
            if (at == null || e.createdAt > at) at = e.createdAt
        }
        return at
    }

    /**
     * Whether lifting a Ban dated [bannedAt] owes [member] its departure Kick: their standing Guestbook
     * entry ([standing], the coalesced one) is a Join at or before the Ban. A Join after it outranks
     * the Kick anyway, and a Leave or Kick already departs them. With the Guestbook unread
     * ([guestbookRead] false) the Kick is written regardless: a spare one loses to a later Join.
     */
    fun departureOwed(
        bannedAt: Long,
        standing: GuestbookEntry?,
        guestbookRead: Boolean = true,
    ): Boolean = !guestbookRead || (standing?.action == GuestbookAction.JOIN && standing.ms <= bannedAt * 1000)
}
