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

import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Writing a Tenure (CORD-04 §9): a ban drops the banned member's Control editions for every reader,
 * except what a Tenure lists. A Mod's Channel survives their ban exactly when the sealer wrote
 * their Tenure first, and the Tenure [ConcordTenure.next] builds is one the fold admits.
 */
class ConcordTenureTest {
    private val cid = ByteArray(32) { 0x37 }
    private val binding = ConcordKeyDerivation.editionBinding(cid)

    private val owner = key()
    private val alice = key()
    private val bob = key()

    private val modRole = "b2".repeat(32)
    private val lounge = "d4".repeat(32)
    private val bobsRoom = "d5".repeat(32)

    private val t0 = 1_700_000_000L
    private var counter = 0

    private fun key() = KeyPair().pubKey.toHexKey()

    private fun bits(vararg b: Int) = ConcordPermissions.of(*b).toWire()

    private fun edition(
        kind: ControlEntityKind,
        eid: String,
        content: String,
        author: String,
        prev: ControlEdition? = null,
    ) = ControlEdition(
        entityKind = kind,
        entityId = eid.hexToByteArray(),
        version = (prev?.version ?: 0) + 1,
        prevHash = prev?.hash,
        authorityCitation = null,
        content = content,
        author = author,
        rumorId = (++counter).toString().padStart(64, '0'),
        createdAt = t0 + counter,
        vsk = kind.wire,
        binding = binding,
    )

    private fun grant(to: String) =
        edition(
            ControlEntityKind.GRANT,
            ConcordKeyDerivation.grantCoordinate(cid, to.hexToByteArray()).toHexKey(),
            """{"member":"$to","role_ids":["$modRole"]}""",
            owner,
        )

    private val base: List<ControlEdition> by lazy {
        listOf(
            edition(ControlEntityKind.RANKED_ROLE, ConcordKeyDerivation.everyoneCoordinate(cid).toHexKey(), """{"permissions":"${bits(ConcordPermissions.VIEW_CHANNEL)}"}""", owner),
            edition(
                ControlEntityKind.RANKED_ROLE,
                modRole,
                """{"role_id":"$modRole","name":"Mod","rank":"M","permissions":"${bits(ConcordPermissions.MANAGE_ROLES, ConcordPermissions.MANAGE_CHANNELS, ConcordPermissions.BAN)}"}""",
                owner,
            ),
            grant(alice),
        )
    }

    private fun cite(
        e: ControlEdition,
        on: List<ControlEdition>,
    ): ControlEdition = e.withCitation(AuthorityResolver.resolve(on, cid, owner).citationFor(e.author))

    /** alice, a Mod, made #lounge. */
    private val world: List<ControlEdition> by lazy {
        base + cite(edition(ControlEntityKind.CHANNEL, lounge, """{"name":"lounge"}""", alice), base)
    }

    private fun ban(who: String) = edition(ControlEntityKind.BANLIST, ConcordKeyDerivation.banlistCoordinate(cid).toHexKey(), """["$who"]""", owner)

    private fun fold(editions: List<ControlEdition>) = ConcordCommunityState.fold(editions, cid, owner, emptyMap(), (t0 + 1000) * 1000, null)

    private fun heads(editions: List<ControlEdition>) = ConcordCommunityState.authorizedHeads(editions, cid, owner).values.mapNotNull { it.known }

    private fun roster(editions: List<ControlEdition>) = assertNotNull(fold(editions).authority.rankedRoster())

    private fun tenure(
        member: String,
        sealer: String,
        content: String,
    ) = edition(ControlEntityKind.TENURE, ConcordKeyDerivation.tenureCoordinate(cid, member.hexToByteArray(), sealer.hexToByteArray()).toHexKey(), content, sealer)

    @Test
    fun aBanUnmakesAModsChannelUnlessTheirTenureSealsIt() {
        val before = fold(world)
        assertTrue(before.isRolesV2)
        assertTrue(lounge in before.channels, "alice's Channel stands while she is a Mod")

        // Without a Tenure, the ban takes her Channel out for every reader.
        assertFalse(lounge in fold(world + ban(alice)).channels)

        // The owner seals her standing first, then bans: the Channel outlives the ban.
        val content = assertNotNull(ConcordTenure.next(roster(world), heads(world), owner, owner, alice, existing = null))
        val parsed = assertNotNull(RankedRosterContent.parseTenure(content))
        assertEquals(alice, parsed.member)
        val entry = parsed.sealed.single()
        assertEquals("M", entry.rank)
        assertTrue(entry.permissions.has(ConcordPermissions.MANAGE_CHANNELS))
        assertTrue(world.last().hashHex in entry.heads)

        val sealed = world + tenure(alice, owner, content) + ban(alice)
        val after = fold(sealed)
        assertTrue(after.authority.isBanned(alice))
        assertTrue(lounge in after.channels, "a Tenure keeps the banned Mod's Channel")

        // Sealing again adds nothing: the entry already there covers it.
        assertNull(ConcordTenure.next(roster(world), heads(world), owner, owner, alice, parsed))
    }

    @Test
    fun aTenureAccumulatesEntriesAndPrunesHeadsNoLongerTheMembers() {
        val first = assertNotNull(ConcordTenure.next(roster(world), heads(world), owner, owner, alice, null))
        val one = assertNotNull(RankedRosterContent.parseTenure(first))
        // The owner rewrites #lounge: alice's head is no longer standing, so a new entry over her
        // next Channel drops it.
        val loungeV1 = world.last()
        val rewritten = edition(ControlEntityKind.CHANNEL, lounge, """{"name":"lounge2"}""", owner, prev = loungeV1)
        val plane0 = world + rewritten
        val plane = plane0 + cite(edition(ControlEntityKind.CHANNEL, bobsRoom, """{"name":"annex"}""", alice), plane0)
        val second = assertNotNull(ConcordTenure.next(roster(plane), heads(plane), owner, owner, alice, one))
        val two = assertNotNull(RankedRosterContent.parseTenure(second))
        val all = two.sealed.flatMap { it.heads }
        assertFalse(loungeV1.hashHex in all, "a head the member no longer holds is pruned")
        assertTrue(plane.last().hashHex in all)
    }

    @Test
    fun nobodySealsTheOwnerThemselvesARolelessMemberOrAPeer() {
        val heads = heads(world)
        val r = roster(world)
        assertNull(ConcordTenure.next(r, heads, owner, owner, owner, null), "the owner needs none")
        assertNull(ConcordTenure.next(r, heads, owner, alice, alice, null), "nobody seals themselves")
        assertNull(ConcordTenure.next(r, heads, owner, owner, bob, null), "bob holds no Role")

        // bob, a fellow Mod, made a Channel: alice doesn't outrank him, the owner does.
        val g = grant(bob)
        val plane0 = world + g
        val plane = plane0 + cite(edition(ControlEntityKind.CHANNEL, bobsRoom, """{"name":"annex"}""", bob), plane0)
        assertNull(ConcordTenure.next(roster(plane), heads(plane), owner, alice, bob, null), "a peer at her own rank")
        assertNotNull(ConcordTenure.next(roster(plane), heads(plane), owner, owner, bob, null))
    }

    @Test
    fun aRoleEditThatDropsABitOrRankReducesItsHolders() {
        val mod = assertNotNull(roster(world).role(modRole))
        assertFalse(ConcordTenure.reducesAuthority(mod, mod), "an unchanged Role reduces nobody")
        assertTrue(ConcordTenure.reducesAuthority(mod, null), "a deletion reduces")
        assertTrue(ConcordTenure.reducesAuthority(mod, mod.copy(permissions = ConcordPermissions.of(ConcordPermissions.MANAGE_ROLES))), "a dropped bit reduces")
        assertTrue(ConcordTenure.reducesAuthority(mod, mod.copy(rank = "N")), "a greater rank key ranks lower")
        assertFalse(ConcordTenure.reducesAuthority(mod, mod.copy(rank = "L")), "moving up reduces nobody")
        val more = mod.copy(permissions = mod.permissions.with(ConcordPermissions.KICK))
        assertFalse(ConcordTenure.reducesAuthority(mod, more), "an added bit reduces nobody")
    }

    @Test
    fun onlyASealerHoldingEveryBitSealsAWholeStanding() {
        val r = roster(world)
        val heads = heads(world)
        assertTrue(ConcordTenure.canSealWhole(r, heads, owner, owner, alice), "the owner seals anyone")
        assertTrue(ConcordTenure.canSealWhole(r, heads, owner, alice, bob), "bob holds no Role: nothing is owed")
        // bob, a fellow Mod: alice holds every bit but doesn't outrank him.
        val g = grant(bob)
        val plane0 = world + g
        val plane = plane0 + cite(edition(ControlEntityKind.CHANNEL, bobsRoom, """{"name":"annex"}""", bob), plane0)
        assertFalse(ConcordTenure.canSealWhole(roster(plane), heads(plane), owner, alice, bob), "a peer can't seal")
        assertTrue(ConcordTenure.canSealWhole(roster(plane), heads(plane), owner, owner, bob))
    }
}
