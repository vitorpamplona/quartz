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

import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEntityKind
import com.vitorpamplona.quartz.concord.cord04Roles.ControlFixtures
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeoutEvent
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeouts
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConcordNicknamesTest {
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

    private fun nick(
        author: String,
        target: String,
        name: String,
        at: Long = t0,
        ms: Int = 0,
        r: AuthorityResolver = roster(),
    ) = rumor(author, ConcordNicknameEvent.build(target, name, if (author == target) null else r.citationFor(author), at, ms))

    private fun names(
        vararg rumors: Event,
        r: AuthorityResolver? = roster(),
    ) = ConcordNicknames.displayNames(ConcordNicknames.fold(rumors.toList(), nowMs, r))

    @Test
    fun buildMatchesTheWireShape() {
        val own = nick(plain, plain, "  Plainy ")
        assertEquals(3315, own.kind)
        assertEquals("Plainy", own.content, "a writer trims it")
        assertEquals(listOf("ms", "p"), own.tags.map { it[0] }, "one's own cites nothing")
        assertTrue(own.isOwnNickname())
        assertEquals(listOf("ms", "p", "vac"), nick(mod, plain, "x").tags.map { it[0] })
        assertIs<ConcordNicknameEvent>(EventFactory.create<Event>(own.id, own.pubKey, own.createdAt, own.kind, own.tags, own.content, ""))
    }

    @Test
    fun aWriterRefusesALongOrControlNickname() {
        assertNull(ConcordNicknames.cleanNickname("a".repeat(33)))
        assertEquals("a".repeat(32), ConcordNicknames.cleanNickname("a".repeat(32)))
        // 32 scalar values, not 32 UTF-16 units: an emoji is one.
        assertEquals("\uD83D\uDE00".repeat(32), ConcordNicknames.cleanNickname("\uD83D\uDE00".repeat(32)))
        assertNull(ConcordNicknames.cleanNickname("tab\there"))
        assertFailsWith<IllegalArgumentException> { ConcordNicknameEvent.build(plain, "bell\u0007") }
    }

    @Test
    fun aReaderDropsControlCharactersAndCutsTo32() {
        fun raw(content: String) = RumorAssembler.assembleRumor<ConcordNicknameEvent>(plain, t0, 3315, arrayOf(arrayOf("p", plain)), content)
        assertNull(raw("new\nline").nickname())
        assertEquals("b".repeat(32), raw("b".repeat(40)).nickname())
        assertTrue(names(raw("new\nline")).isEmpty())
    }

    @Test
    fun aMemberNamesThemselvesOnALegacyRoster() {
        assertEquals(mapOf(plain to "Plainy"), names(nick(plain, plain, "Plainy")))
        // Before anything is folded, one's own still counts; nobody else's does.
        assertEquals(mapOf(plain to "Plainy"), names(nick(plain, plain, "Plainy"), r = null))
        assertTrue(names(nick(mod, plain, "Modded"), r = null).isEmpty())
    }

    @Test
    fun someoneElsesTakesManageNicknamesAndAnOutrank() {
        assertEquals(mapOf(plain to "Modded"), names(nick(mod, plain, "Modded")))
        assertEquals(mapOf(mod to "Lowered"), names(nick(admin, mod, "Lowered")))
        assertTrue(names(nick(mod, admin, "Up")).isEmpty(), "5 does not outrank 1")
        assertTrue(names(nick(other, plain, "Rogue")).isEmpty(), "no MANAGE_NICKNAMES")
        assertTrue(names(nick(admin, owner, "Boss")).isEmpty(), "nobody names the owner but the owner")
        assertEquals(mapOf(owner to "Boss"), names(nick(owner, owner, "Boss")))
    }

    @Test
    fun theNewestDecidesAndAnEmptyOneClears() {
        val first = nick(plain, plain, "One", at = t0)
        val second = nick(mod, plain, "Two", at = t0 + 1)
        assertEquals(mapOf(plain to "Two"), names(first, second))
        val cleared = nick(plain, plain, "", at = t0 + 2)
        assertTrue(names(first, second, cleared).isEmpty())
    }

    @Test
    fun aBannedSignerNamesNobody() {
        assertTrue(names(nick(mod, plain, "Modded"), r = roster(banlist(mod))).isEmpty())
    }

    @Test
    fun aRunningTimeoutSilencesTheirOwnNicknames() {
        val r = roster()
        val own = nick(plain, plain, "Loud", at = t0 - 10)
        val timeout = RumorAssembler.assembleRumor(owner, ConcordTimeoutEvent.build(plain, t0 + 600, null, t0, 0))
        val timeouts = ConcordTimeouts.fold(listOf(timeout), nowMs, r)
        assertTrue(ConcordNicknames.fold(listOf(own), nowMs, r, timeouts).isEmpty())
        // A moderator's Nickname for them still stands.
        assertEquals("Hushed", ConcordNicknames.fold(listOf(own, nick(mod, plain, "Hushed")), nowMs, r, timeouts)[plain]?.nickname)
    }

    @Test
    fun displayStripsSpoofingFormatCharacters() {
        assertEquals("evil", ConcordNicknames.displayNickname("\u202Eevil\u200B "))
        assertTrue(names(nick(plain, plain, "\u202E")).isEmpty(), "a name of format characters alone shows nothing")
    }
}
