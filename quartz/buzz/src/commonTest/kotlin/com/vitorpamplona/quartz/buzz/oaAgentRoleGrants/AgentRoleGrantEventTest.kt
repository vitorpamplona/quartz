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
package com.vitorpamplona.quartz.buzz.oaAgentRoleGrants

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentRoleGrantEventTest {
    private val owner = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
    private val agent = "c6047f9441ed7d6d3045406e95c07cd85c778e4b8cef3ca7abac09b95c709ee5"
    private val relay = "f9308a019258c31049344f85f89d5229b531c845836f99b08601f113bce036f9"
    private val group = "7d2f9a1e-3b4c-4d5e-8f60-718293a4b5c6"

    private fun ev(
        tags: Array<Array<String>>,
        createdAt: Long = 100,
        id: String = "11".repeat(32),
        pubKey: String = owner,
        content: String = "",
    ) = EventFactory.create<Event>(id, pubKey, createdAt, AgentRoleGrantEvent.KIND, tags, content, "ff".repeat(64)) as AgentRoleGrantEvent

    private fun active(
        role: AgentRole = AgentRole.ADMIN,
        createdAt: Long = 100,
        id: String = "11".repeat(32),
        groupId: String = group,
    ) = ev(AgentRoleGrantEvent.build(agent, role, relay, groupId, createdAt).tags, createdAt, id)

    @Test
    fun activeGrantMatchesTheSpecExample() {
        // NIP-OA §Delegation "Grant": d, p, role, a, state; empty content.
        val tpl = AgentRoleGrantEvent.build(agent, AgentRole.ADMIN, relay, group, createdAt = 100)
        assertEquals(30181, tpl.kind)
        assertEquals("", tpl.content)
        assertEquals(
            listOf(
                listOf("d", "$agent:admin:$group"),
                listOf("p", agent),
                listOf("role", "admin"),
                listOf("a", "39000:$relay:$group"),
                listOf("state", "active"),
            ),
            tpl.tags.map { it.toList() },
        )

        val e = active()
        assertIs<AgentRoleGrantEvent>(e)
        assertEquals(agent, e.agent())
        assertEquals(AgentRole.ADMIN, e.role())
        assertEquals(relay, e.relayPubKey())
        assertEquals(group, e.groupId())
        assertTrue(e.isActive())
        assertNull(e.retires())
        assertNull(e.validate())
        assertEquals("$agent:admin:$group", e.dTag())
    }

    @Test
    fun retireNamesTheGrantItRetires() {
        val current = active(createdAt = 100)
        val tpl = AgentRoleGrantEvent.buildRetire(current, createdAt = 100)
        val retire = ev(tpl.tags, createdAt = 101, id = "22".repeat(32))
        assertTrue(retire.isRetired())
        assertEquals(current.id, retire.retires())
        assertEquals(current.dTag(), retire.dTag())
        assertNull(retire.validate())
        // Default date: after the grant it replaces, so it never loses a same-second tie.
        assertTrue(AgentRoleGrantEvent.buildRetire(active(createdAt = 4_000_000_000)).createdAt > 4_000_000_000)
    }

    @Test
    fun shapeRulesAreTheRelays() {
        val good = AgentRoleGrantEvent.build(agent, AgentRole.USE, relay, group).tags

        fun without(name: String) = good.filter { it[0] != name }.toTypedArray()

        fun with(vararg extra: Array<String>) = good + extra

        fun replaced(
            name: String,
            value: String,
        ) = good.map { if (it[0] == name) arrayOf(name, value) else it }.toTypedArray()

        assertEquals(AgentRoleGrantRejection.CONTENT_NOT_EMPTY, ev(good, content = "x").validate())
        assertEquals(AgentRoleGrantRejection.TAG_COUNT, ev(without("state")).validate())
        assertEquals(AgentRoleGrantRejection.TAG_COUNT, ev(with(arrayOf("role", "use"))).validate())
        assertEquals(AgentRoleGrantRejection.AGENT_NOT_HEX, ev(replaced("p", agent.uppercase())).validate())
        assertEquals(AgentRoleGrantRejection.UNKNOWN_ROLE, ev(replaced("role", "owner")).validate())
        assertEquals(AgentRoleGrantRejection.UNKNOWN_STATE, ev(replaced("state", "paused")).validate())
        assertEquals(AgentRoleGrantRejection.GROUP_ADDRESS, ev(replaced("a", "30023:$relay:$group")).validate())
        assertEquals(AgentRoleGrantRejection.D_MISMATCH, ev(replaced("d", "$agent:admin:$group")).validate())
        assertEquals(AgentRoleGrantRejection.ACTIVE_WITH_E, ev(with(arrayOf("e", "33".repeat(32)))).validate())
        assertEquals(AgentRoleGrantRejection.RETIRED_WITHOUT_E, ev(replaced("state", "retired")).validate())
        assertEquals(AgentRoleGrantRejection.E_NOT_HEX, ev(replaced("state", "retired") + arrayOf(arrayOf("e", "AB".repeat(32)))).validate())
        // Unknown tags are ignored, so clients can add tags later.
        assertNull(ev(with(arrayOf("client", "amethyst"))).validate())
    }

    @Test
    fun buildRefusesWhatTheRelayWould() {
        assertFailsWith<IllegalArgumentException> { AgentRoleGrantEvent.build(agent.uppercase(), AgentRole.ADMIN, relay, group) }
        assertFailsWith<IllegalArgumentException> { AgentRoleGrantEvent.build(agent, AgentRole.ADMIN, relay, "") }
    }

    @Test
    fun currentIsTheNewestAtEachAddress() {
        val first = active(createdAt = 100, id = "11".repeat(32))
        val retire = ev(AgentRoleGrantEvent.buildRetire(first, 101).tags, createdAt = 101, id = "22".repeat(32))
        val again = active(createdAt = 102, id = "33".repeat(32))
        val use = active(role = AgentRole.USE, createdAt = 50, id = "44".repeat(32))

        assertEquals(setOf(retire.id, use.id), AgentRoleGrants.current(listOf(first, retire, use)).map { it.id }.toSet())
        assertEquals(setOf(again.id, use.id), AgentRoleGrants.current(listOf(again, first, retire, use)).map { it.id }.toSet())
        // A same-second tie goes to the lowest id.
        val tieLow = active(createdAt = 200, id = "05".repeat(32))
        val tieHigh = active(createdAt = 200, id = "f5".repeat(32))
        assertEquals(listOf(tieLow.id), AgentRoleGrants.current(listOf(tieHigh, tieLow)).map { it.id })

        assertEquals(listOf(use.id), AgentRoleGrants.activeFor(agent, owner, listOf(first, retire, use)).map { it.id })
        // A grant signed by anyone but the agent's recorded owner gives nothing.
        assertTrue(AgentRoleGrants.activeFor(agent, relay, listOf(again, use)).isEmpty())
    }
}
