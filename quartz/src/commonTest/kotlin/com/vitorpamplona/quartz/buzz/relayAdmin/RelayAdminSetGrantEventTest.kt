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
package com.vitorpamplona.quartz.buzz.relayAdmin

import com.vitorpamplona.quartz.buzz.relayAdmin.tags.CommunityGrant
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.SetGrantTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.tags.RelayMember
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayAdminSetGrantEventTest {
    private val target = "a".repeat(64)
    private val other = "b".repeat(64)

    private fun ev(tags: Array<Array<String>>) = RelayAdminSetGrantEvent("00".repeat(32), "cc".repeat(32), 1, tags, "", "ff".repeat(64))

    @Test
    fun buildMatchesTheRelaysShape() {
        // NOSTR.md "Community maintainers": ["p", <member>] and exactly one ["grant", "maintainer", "true"|"false"].
        val tpl = RelayAdminSetGrantEvent.build(target, CommunityGrant.MAINTAINER, enabled = true)
        assertEquals(9034, tpl.kind)
        assertEquals("", tpl.content)
        assertEquals(listOf(listOf("p", target), listOf("grant", "maintainer", "true")), tpl.tags.map { it.toList() })

        val e = ev(tpl.tags)
        assertEquals(target, e.target())
        assertEquals(SetGrantTag("maintainer", true), e.grantChange())

        val revoke = RelayAdminSetGrantEvent.build(target, CommunityGrant.MAINTAINER, enabled = false)
        assertEquals(SetGrantTag("maintainer", false), ev(revoke.tags).grantChange())
    }

    @Test
    fun noneOrTwoGrantTagsReadAsNoChange() {
        assertNull(ev(arrayOf(arrayOf("p", target))).grantChange())
        assertNull(ev(arrayOf(arrayOf("p", target), arrayOf("grant", "maintainer", "true"), arrayOf("grant", "maintainer", "false"))).grantChange())
        assertNull(ev(arrayOf(arrayOf("p", target), arrayOf("grant", "maintainer", "yes"))).grantChange())
        assertNull(ev(arrayOf(arrayOf("p", target), arrayOf("grant", "maintainer"))).grantChange())
    }

    @Test
    fun factoryMakesTheClass() {
        val e = EventFactory.create<Event>("00".repeat(32), "cc".repeat(32), 1, 9034, arrayOf(arrayOf("p", target), arrayOf("grant", "maintainer", "true")), "", "ff".repeat(64))
        assertIs<RelayAdminSetGrantEvent>(e)
    }

    @Test
    fun rosterGrantsFollowTheMemberTags() {
        // buzz-db relay_members.rs: member tags carry the role, then one grant tag per held grant.
        val tags =
            arrayOf(
                arrayOf("-"),
                arrayOf("member", target, "owner"),
                arrayOf("member", other, "member"),
                arrayOf("grant", other, "maintainer"),
                arrayOf("grant", other, "moderator"),
                arrayOf("grant", other, "maintainer"),
                arrayOf("grant", "not-hex", "maintainer"),
                arrayOf("grant", target),
            )
        val roster = RelayMembershipListEvent("00".repeat(32), "dd".repeat(32), 1, tags, "", "ff".repeat(64))
        assertEquals(listOf(RelayMember(target, listOf("owner")), RelayMember(other, listOf("member"))), roster.membersWithRoles())
        assertEquals(mapOf(other to listOf("maintainer", "moderator")), roster.tags.buzzRosterGrants())
        assertTrue(arrayOf(arrayOf("member", target)).buzzRosterGrants().isEmpty())
    }
}
