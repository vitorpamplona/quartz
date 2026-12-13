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
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** CORD-04 §6 "Lifting a Ban": the departure Kick's date and when it is owed. */
class ConcordBanLiftTest {
    private val cid = ByteArray(32) { 0x29 }
    private val owner = KeyPair().pubKey.toHexKey()
    private val alice = KeyPair().pubKey.toHexKey()
    private val bob = KeyPair().pubKey.toHexKey()
    private val banEid = ConcordKeyDerivation.banlistCoordinate(cid).toHexKey()
    private var counter = 0

    private fun banlist(
        members: List<String>,
        createdAt: Long,
        prev: ControlEdition? = null,
        author: String = owner,
    ) = ControlEdition(
        entityKind = ControlEntityKind.BANLIST,
        entityId = banEid.hexToByteArray(),
        version = (prev?.version ?: 0) + 1,
        prevHash = prev?.hash,
        authorityCitation = null,
        content = members.joinToString(",", "[", "]") { "\"$it\"" },
        author = author,
        rumorId = (++counter).toString().padStart(64, '0'),
        createdAt = createdAt,
    )

    @Test
    fun theBanIsDatedByTheNewestEditionNamingTheMember() {
        val v1 = banlist(listOf(alice), 1_000)
        val v2 = banlist(listOf(alice, bob), 2_000, v1)
        val v3 = banlist(listOf(bob), 3_000, v2)
        // alice was named last at v2, though v3 (the head) lifted her.
        assertEquals(2_000L, ConcordBanLift.bannedAt(listOf(v1, v2, v3), cid, owner, alice))
        assertEquals(3_000L, ConcordBanLift.bannedAt(listOf(v1, v2, v3), cid, owner, bob))
        assertNull(ConcordBanLift.bannedAt(listOf(v1), cid, owner, bob), "never banned")
        assertNull(ConcordBanLift.bannedAt(listOf(banlist(listOf(owner), 1_000)), cid, owner, owner), "the owner is never banned")
    }

    @Test
    fun anEditionWhoseSignerMayNotBanTheMemberDoesNotDateIt() {
        val forged = banlist(listOf(alice), 5_000, author = bob)
        assertNull(ConcordBanLift.bannedAt(listOf(forged), cid, owner, alice))
    }

    @Test
    fun theDepartureIsOwedOnlyToAStandingJoinThatPredatesTheBan() {
        fun entry(
            action: GuestbookAction,
            at: Long,
        ) = GuestbookEntry(alice, action, at, null, null)
        assertTrue(ConcordBanLift.departureOwed(2_000, entry(GuestbookAction.JOIN, 1_000)))
        assertTrue(ConcordBanLift.departureOwed(2_000, entry(GuestbookAction.JOIN, 2_000)), "a Join in the Ban's second")
        assertFalse(ConcordBanLift.departureOwed(2_000, entry(GuestbookAction.JOIN, 2_001)), "they already came back")
        assertFalse(ConcordBanLift.departureOwed(2_000, entry(GuestbookAction.LEAVE, 1_000)), "they had left")
        assertFalse(ConcordBanLift.departureOwed(2_000, null))
        assertTrue(ConcordBanLift.departureOwed(2_000, null, guestbookRead = false), "unread: write it anyway")
    }
}
