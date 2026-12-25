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

import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEntityKind
import com.vitorpamplona.quartz.concord.cord04Roles.ControlFixtures
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConcordTimeoutsTest {
    private val owner = "0f".repeat(32)
    private val admin = "a1".repeat(32)
    private val mod = "b2".repeat(32)
    private val plain = "c3".repeat(32)
    private val other = "d4".repeat(32)
    private val adminRole = "11".repeat(32)
    private val modRole = "22".repeat(32)

    private fun role(
        roleId: String,
        json: String,
    ) = ControlEdition(ControlEntityKind.ROLE, roleId.hexToByteArray(), 1, null, null, json, owner, "role-$roleId", 0)

    private fun grant(
        member: String,
        roleIds: List<String>,
    ) = ControlEdition(
        ControlEntityKind.GRANT,
        ControlFixtures.grantEid(member).hexToByteArray(),
        1,
        null,
        null,
        """{"member":"$member","role_ids":[${roleIds.joinToString(",") { "\"$it\"" }}]}""",
        owner,
        "grant-$member",
        0,
    )

    private fun banlist(vararg banned: String) = ControlEdition(ControlEntityKind.BANLIST, ControlFixtures.banlistEid().hexToByteArray(), 1, null, null, "[${banned.joinToString(",") { "\"$it\"" }}]", owner, "ban", 0)

    /** Admin at position 1 (MODERATE_MEMBERS | MANAGE_NICKNAMES), Mod at position 5 (the same bits). */
    private fun roster(vararg extra: ControlEdition): AuthorityResolver =
        ControlFixtures.resolve(
            listOf(
                role(adminRole, """{"name":"Admin","position":1,"permissions":"335544320"}"""),
                role(modRole, """{"name":"Mod","position":5,"permissions":"335544320"}"""),
                grant(admin, listOf(adminRole)),
                grant(mod, listOf(modRole)),
            ) + extra,
            owner,
        )

    private fun <T : Event> rumor(
        author: String,
        template: EventTemplate<T>,
    ): T = RumorAssembler.assembleRumor(author, template)

    private val t0 = 1_800_000_000L
    private val nowMs = (t0 + 60) * 1000

    private fun timeout(
        author: String,
        target: String,
        until: Long,
        at: Long = t0,
        ms: Int = 0,
        r: AuthorityResolver = roster(),
    ) = rumor(author, ConcordTimeoutEvent.build(target, until, r.citationFor(author), at, ms))

    @Test
    fun buildMatchesTheWireShape() {
        // CORD-02 §5: content "", one p, one until, the vac; plus the ms remainder.
        val ev = timeout(owner, plain, t0 + 600, ms = 12)
        assertEquals(3314, ev.kind)
        assertEquals("", ev.content)
        assertEquals(listOf("ms", "p", "until"), ev.tags.map { it[0] })
        assertEquals(listOf("until", (t0 + 600).toString()), ev.tags[2].toList())
        assertEquals(plain, ev.target())
        assertEquals(t0 + 600, ev.until())
        assertEquals((t0 * 1000) + 12, ev.orderingMs())
        assertIs<ConcordTimeoutEvent>(EventFactory.create<Event>(ev.id, ev.pubKey, ev.createdAt, ev.kind, ev.tags, ev.content, ""))
        // A moderator's cites their Grant.
        assertEquals("vac", timeout(mod, plain, t0 + 600).tags.last()[0])
    }

    @Test
    fun untilIsCappedAt28DaysPastTheRumor() {
        val ev = timeout(owner, plain, t0 + 100L * 24 * 3600)
        assertEquals(t0 + ConcordTimeoutEvent.MAX_DURATION_SECS, ev.effectiveUntil())
        val folded = ConcordTimeouts.fold(listOf(ev), nowMs, roster())
        assertEquals(t0 + ConcordTimeoutEvent.MAX_DURATION_SECS, folded[plain]?.untilSecs)
    }

    @Test
    fun aRepeatedOrMalformedTagDropsIt() {
        fun raw(tags: Array<Array<String>>) = RumorAssembler.assembleRumor<ConcordTimeoutEvent>(owner, t0, 3314, tags, "")
        val until = arrayOf("until", (t0 + 60).toString())
        assertNull(raw(arrayOf(arrayOf("p", plain), until, until)).until())
        assertNull(raw(arrayOf(arrayOf("p", plain), arrayOf("until", "-5"))).until())
        assertNull(raw(arrayOf(arrayOf("p", plain), arrayOf("until", "1e9"))).until())
        assertNull(raw(arrayOf(arrayOf("p", plain), arrayOf("p", other), until)).target())
        assertNull(raw(arrayOf(arrayOf("p", "zz"), until)).target())
        // Leading zeros are digits all the same, and a value past a Long still fits a u64.
        assertEquals(60L, raw(arrayOf(arrayOf("p", plain), arrayOf("until", "0060"))).until())
        assertEquals(Long.MAX_VALUE, raw(arrayOf(arrayOf("p", plain), arrayOf("until", "18446744073709551615"))).until())
        assertNull(raw(arrayOf(arrayOf("p", plain), arrayOf("until", "18446744073709551616"))).until())
    }

    @Test
    fun onlyAModeratorWhoOutranksTheTargetCounts() {
        val r = roster()
        val nowSecs = nowMs / 1000

        fun runs(
            author: String,
            target: String,
        ) = ConcordTimeouts.fold(listOf(timeout(author, target, t0 + 600, r = r)), nowMs, r)[target]?.isRunning(nowSecs) == true
        assertTrue(runs(owner, plain))
        assertTrue(runs(mod, plain))
        assertTrue(runs(admin, mod))
        assertFalse(runs(mod, admin), "5 does not outrank 1")
        assertFalse(runs(mod, mod), "equal cannot act on equal")
        assertFalse(runs(plain, other), "no MODERATE_MEMBERS")
        assertFalse(runs(admin, owner), "the owner is never a target")
        assertTrue(ConcordTimeouts.fold(listOf(timeout(owner, plain, t0 + 600)), nowMs, null).isEmpty(), "nothing folded, nobody may")
    }

    @Test
    fun aBannedModeratorOrAnUncitedOneTimesNobodyOut() {
        val banned = roster(banlist(mod))
        assertTrue(ConcordTimeouts.fold(listOf(timeout(mod, plain, t0 + 600)), nowMs, banned).isEmpty())
        val uncited = rumor(mod, ConcordTimeoutEvent.build(plain, t0 + 600, null, t0, 0))
        assertTrue(ConcordTimeouts.fold(listOf(uncited), nowMs, roster()).isEmpty())
    }

    @Test
    fun theNewestDecidesAndALiftEndsIt() {
        val r = roster()
        val first = timeout(mod, plain, t0 + 600, at = t0)
        val lift = rumor(owner, ConcordTimeoutEvent.lift(plain, null, t0 + 10, 0))
        val folded = ConcordTimeouts.fold(listOf(lift, first), nowMs, r)
        assertEquals(lift.id, folded[plain]?.rumorId)
        assertFalse(folded[plain]!!.isRunning(nowMs / 1000))
        assertTrue(ConcordTimeouts.running(folded, nowMs / 1000).isEmpty())
    }

    @Test
    fun aTimeoutPastTheHorizonIsDropped() {
        val future = timeout(owner, plain, t0 + 100_000, at = t0 + 2 * 3600)
        assertTrue(ConcordTimeouts.fold(listOf(future), nowMs, roster()).isEmpty())
    }

    @Test
    fun theWindowCoversPostsFromItsStartToUntil() {
        val folded = ConcordTimeouts.fold(listOf(timeout(owner, plain, t0 + 600)), nowMs, roster())[plain]!!
        val nowSecs = nowMs / 1000
        assertFalse(folded.covers(t0 - 1, nowSecs))
        assertTrue(folded.covers(t0, nowSecs))
        assertTrue(folded.covers(t0 + 599, nowSecs))
        assertFalse(folded.covers(t0 + 600, nowSecs))
        assertFalse(folded.covers(t0 + 10, t0 + 600), "a Timeout no longer running collapses nothing")
    }

    @Test
    fun nextMsDatesStrictlyAfterTheNewest() {
        assertEquals(5_000L, ConcordTimeouts.nextMs(null, 5_000L))
        assertEquals(7_001L, ConcordTimeouts.nextMs(7_000L, 5_000L))
        // Never past the horizon.
        assertEquals(5_000L + 3_600_000L, ConcordTimeouts.nextMs(10_000_000L, 5_000L))
    }
}
