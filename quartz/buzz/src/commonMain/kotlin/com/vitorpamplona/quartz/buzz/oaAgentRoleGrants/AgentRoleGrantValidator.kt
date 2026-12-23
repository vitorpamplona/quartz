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

import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/** Why a kind:30181 grant's shape is refused (the relay's "tag shape" check). */
enum class AgentRoleGrantRejection {
    CONTENT_NOT_EMPTY,
    TAG_COUNT,
    AGENT_NOT_HEX,
    UNKNOWN_ROLE,
    UNKNOWN_STATE,
    GROUP_ADDRESS,
    D_MISMATCH,
    ACTIVE_WITH_E,
    RETIRED_WITHOUT_E,
    E_NOT_HEX,
}

/**
 * The shape rules NIP-OA §Delegation puts on a grant, which every relay checks before its storage
 * checks: `d`, `p`, `role`, `a` and `state` each exactly once, `content` empty, `p` and `e` 64
 * lowercase hex, `d` = `<p>:<role>:<group id of a>`, an `e` exactly on a retirement. Whether `a`
 * names *this* relay's key, who signed it and whether the group exists are the relay's to decide.
 */
object AgentRoleGrantValidator {
    private val SINGLE = arrayOf("d", "p", "role", "a", "state")

    fun validate(
        tags: TagArray,
        content: String,
    ): AgentRoleGrantRejection? {
        if (content.isNotEmpty()) return AgentRoleGrantRejection.CONTENT_NOT_EMPTY
        for (name in SINGLE) {
            if (tags.count { it.isNotEmpty() && it[0] == name } != 1) return AgentRoleGrantRejection.TAG_COUNT
        }
        val eTags = tags.filter { it.isNotEmpty() && it[0] == "e" }
        if (eTags.size > 1) return AgentRoleGrantRejection.TAG_COUNT

        fun value(name: String) = tags.first { it.isNotEmpty() && it[0] == name }.getOrNull(1) ?: ""

        val agent = value("p")
        if (!OwnerAttestation.isLowercaseHex(agent, 64)) return AgentRoleGrantRejection.AGENT_NOT_HEX
        val role = AgentRole.parse(value("role")) ?: return AgentRoleGrantRejection.UNKNOWN_ROLE
        val state = AgentGrantState.parse(value("state")) ?: return AgentRoleGrantRejection.UNKNOWN_STATE
        val address = value("a")
        val relay = AgentRoleGrantAddress.relayOf(address)
        val group = AgentRoleGrantAddress.groupOf(address)
        if (relay == null || group == null || !OwnerAttestation.isLowercaseHex(relay, 64)) return AgentRoleGrantRejection.GROUP_ADDRESS
        if (value("d") != AgentRoleGrantEvent.dTagFor(agent, role, group)) return AgentRoleGrantRejection.D_MISMATCH
        when (state) {
            AgentGrantState.ACTIVE -> {
                if (eTags.isNotEmpty()) return AgentRoleGrantRejection.ACTIVE_WITH_E
            }

            AgentGrantState.RETIRED -> {
                val e = eTags.firstOrNull() ?: return AgentRoleGrantRejection.RETIRED_WITHOUT_E
                if (!OwnerAttestation.isLowercaseHex(e.getOrNull(1) ?: "", 64)) return AgentRoleGrantRejection.E_NOT_HEX
            }
        }
        return null
    }
}

/**
 * The reading rules of NIP-OA §Reading Grants, without the relay's own state: of the grants a read
 * returned, the **current** one at each address `(30181, signer, d)` is the newest by `created_at`,
 * ties going to the lowest id (NIP-01). Malformed grants are dropped first.
 */
object AgentRoleGrants {
    /** The current well-formed grant at each address among [grants]. */
    fun current(grants: Iterable<AgentRoleGrantEvent>): List<AgentRoleGrantEvent> {
        val best = LinkedHashMap<String, AgentRoleGrantEvent>()
        for (grant in grants) {
            if (!grant.isWellFormed()) continue
            val key = grant.addressTag()
            val held = best[key]
            if (held == null || grant.createdAt > held.createdAt || (grant.createdAt == held.createdAt && grant.id < held.id)) {
                best[key] = grant
            }
        }
        return best.values.toList()
    }

    /**
     * The active grants on [agent] among [grants] whose signer is [recordedOwner], the agent's
     * current recorded owner on that relay: a grant by anyone else gives nothing.
     */
    fun activeFor(
        agent: String,
        recordedOwner: String,
        grants: Iterable<AgentRoleGrantEvent>,
    ): List<AgentRoleGrantEvent> = current(grants).filter { it.isActive() && it.agent() == agent && it.pubKey == recordedOwner }
}
