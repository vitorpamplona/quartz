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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Buzz agent role grant (`kind:30181`, NIP-OA "Delegation"): an agent's recorded owner delegates
 * a [role][AgentRole] on the agent to a group, signed by the owner. The signed grant is the record:
 * the relay has no binding table, and a grant never changes the agent's owner or its sessions.
 *
 * - `d` = `<agent pubkey>:<role>:<group id>`, so `(30181, owner, d)` holds one grant per agent,
 *   role and group.
 * - `p` = the agent (64 lowercase hex), `role` = `admin` | `use`, `a` =
 *   `39000:<relay pubkey>:<group id>` (the group's relay-signed metadata on that relay),
 *   `state` = `active` | `retired`. Each exactly once; `content` empty; other tags ignored.
 * - A retirement repeats the `d` with `state` `retired` and an `e` naming the grant it retires
 *   (so a delayed retire can't retire a newer grant). An active grant carries no `e`. Retirement
 *   is the only revocation: relays refuse a NIP-09 deletion of this kind.
 *
 * `admin` covers `use`; an owner may grant `use` to many groups and `admin` to at most one
 * non-deleted group at a time. The relay enforces only channel placement by the `admin` group's
 * roster (owners, admins and members may add an `owner_only` agent to channels and remove it from
 * ones they are in); the agent's host enforces `use`. Relays gate new active grants behind an
 * operator switch (`BUZZ_AGENT_BINDINGS`) but always accept retirements.
 *
 * Readers take the current grant at an address ([AgentRoleGrants.current]), check its state, and
 * check that its signer is the agent's current recorded owner on that relay.
 *
 * Ground truth: Buzz `docs/nips/NIP-OA.md` §Delegation and
 * `buzz-relay/src/handlers/agent_grant.rs` (block/buzz 918bd6297, #10212).
 */
@Immutable
class AgentRoleGrantEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    /** The agent the grant is about — the single `p` tag. */
    fun agent(): HexKey? = tags.agentGrantAgent()

    /** The `role` value (`admin` / `use`, or an unknown string). */
    fun roleName(): String? = tags.agentGrantRole()

    fun role(): AgentRole? = AgentRole.parse(roleName())

    /** The group's `39000:<relay pubkey>:<group id>` address, as the `a` tag carries it. */
    fun groupAddressId(): String? = tags.agentGrantGroupAddressId()

    /** The relay key that signs the group's metadata (the `a` tag's pubkey part). */
    fun relayPubKey(): HexKey? = groupAddressId()?.let { AgentRoleGrantAddress.relayOf(it) }

    /** The group id (the `a` tag's `d` part). */
    fun groupId(): String? = groupAddressId()?.let { AgentRoleGrantAddress.groupOf(it) }

    fun stateName(): String? = tags.agentGrantState()

    fun state(): AgentGrantState? = AgentGrantState.parse(stateName())

    fun isActive() = state() == AgentGrantState.ACTIVE

    fun isRetired() = state() == AgentGrantState.RETIRED

    /** For a retirement, the id of the grant it retires (the `e` tag). */
    fun retires(): HexKey? = tags.agentGrantRetires()

    /** Why the relay would refuse this grant's shape, or null when it is well formed. */
    fun validate(): AgentRoleGrantRejection? = AgentRoleGrantValidator.validate(tags, content)

    fun isWellFormed() = validate() == null

    companion object {
        const val KIND = 30181

        /** The `d` of the grant of [role] on [agent] to [groupId]. */
        fun dTagFor(
            agent: HexKey,
            role: AgentRole,
            groupId: String,
        ) = "$agent:${role.code}:$groupId"

        /** The `a` naming [groupId] on the relay whose key is [relayPubKey]. */
        fun groupAddressFor(
            relayPubKey: HexKey,
            groupId: String,
        ) = "${GroupMetadataEvent.KIND}:$relayPubKey:$groupId"

        /**
         * An active grant of [role] on [agent] to the group [groupId] on the relay [relayPubKey].
         * Sign it as the agent's recorded owner; when it replaces an earlier grant at the same
         * address, pass a [createdAt] later than that one's.
         */
        fun build(
            agent: HexKey,
            role: AgentRole,
            relayPubKey: HexKey,
            groupId: String,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<AgentRoleGrantEvent>.() -> Unit = {},
        ): EventTemplate<AgentRoleGrantEvent> = template(agent, role, relayPubKey, groupId, AgentGrantState.ACTIVE, null, createdAt, initializer)

        /**
         * Retires [current], the grant now at its address: the same `d`, `state` `retired` and an
         * `e` naming [current]. Dated after it, as the relay refuses a retire that loses a
         * same-second tie.
         */
        fun buildRetire(
            current: AgentRoleGrantEvent,
            createdAt: Long = maxOf(TimeUtils.now(), current.createdAt + 1),
            initializer: TagArrayBuilder<AgentRoleGrantEvent>.() -> Unit = {},
        ): EventTemplate<AgentRoleGrantEvent> {
            val agent = requireNotNull(current.agent()) { "grant ${current.id} names no agent" }
            val role = requireNotNull(current.role()) { "grant ${current.id} names no known role" }
            val relay = requireNotNull(current.relayPubKey()) { "grant ${current.id} names no group" }
            val group = requireNotNull(current.groupId()) { "grant ${current.id} names no group" }
            return template(agent, role, relay, group, AgentGrantState.RETIRED, current.id, createdAt, initializer)
        }

        private fun template(
            agent: HexKey,
            role: AgentRole,
            relayPubKey: HexKey,
            groupId: String,
            state: AgentGrantState,
            retires: HexKey?,
            createdAt: Long,
            initializer: TagArrayBuilder<AgentRoleGrantEvent>.() -> Unit,
        ): EventTemplate<AgentRoleGrantEvent> {
            require(OwnerAttestation.isLowercaseHex(agent, 64)) { "agent must be 64 lowercase hex characters" }
            require(OwnerAttestation.isLowercaseHex(relayPubKey, 64)) { "relay key must be 64 lowercase hex characters" }
            require(groupId.isNotEmpty() && ':' !in groupId) { "group id must be non-empty and hold no ':'" }
            retires?.let { require(OwnerAttestation.isLowercaseHex(it, 64)) { "retired grant id must be 64 lowercase hex characters" } }
            return eventTemplate(KIND, "", createdAt) {
                addUnique(DTag.assemble(dTagFor(agent, role, groupId)))
                addUnique(PTag.assemble(agent, null))
                addUnique(AgentRoleTag.assemble(role.code))
                addUnique(ATag.assemble(groupAddressFor(relayPubKey, groupId), null))
                addUnique(AgentGrantStateTag.assemble(state.code))
                retires?.let { addUnique(ETag.assemble(it, null, null)) }
                initializer()
            }
        }
    }
}
