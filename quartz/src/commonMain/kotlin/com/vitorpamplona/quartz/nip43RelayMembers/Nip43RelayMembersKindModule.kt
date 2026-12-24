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
@file:Suppress("DEPRECATION")

package com.vitorpamplona.quartz.nip43RelayMembers

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip43RelayMembers.addMember.RelayAddMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.inviteRequest.RelayInviteRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.joinRequest.RelayJoinRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.leaveRequest.RelayLeaveRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.removeMember.RelayRemoveMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRoleEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip43RelayMembers` for `KindRegistry`:
 * `RelayAddMemberEvent` (8000), `RelayRemoveMemberEvent` (8001), `RelayMembershipListEvent`
 * (13534), `RelayRoleEvent` (33534), `RelayJoinRequestEvent` (28934), `RelayInviteRequestEvent`
 * (28935), `RelayLeaveRequestEvent` (28936).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip43RelayMembersKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(RelayAddMemberEvent.KIND, RelayRemoveMemberEvent.KIND, RelayMembershipListEvent.KIND, RelayRoleEvent.KIND, RelayJoinRequestEvent.KIND, RelayInviteRequestEvent.KIND, RelayLeaveRequestEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            RelayAddMemberEvent.KIND -> {
                RelayAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRemoveMemberEvent.KIND -> {
                RelayRemoveMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayMembershipListEvent.KIND -> {
                RelayMembershipListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRoleEvent.KIND -> {
                RelayRoleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayJoinRequestEvent.KIND -> {
                RelayJoinRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayInviteRequestEvent.KIND -> {
                RelayInviteRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayLeaveRequestEvent.KIND -> {
                RelayLeaveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 33534 -- a relay role's label is its name; the description explains it.
                is RelayRoleEvent -> {
                    tiers(event, event.label(), event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                RelayAddMemberEvent.KIND to KindName("Relay Add Member", "43"),
                RelayRemoveMemberEvent.KIND to KindName("Relay Remove Member", "43"),
                RelayMembershipListEvent.KIND to KindName("Relay Memberships", "43"),
                RelayRoleEvent.KIND to KindName("Relay Role", "43"),
                RelayJoinRequestEvent.KIND to KindName("Relay Join Request", "43"),
                RelayInviteRequestEvent.KIND to KindName("Relay Invite Request", "43"),
                RelayLeaveRequestEvent.KIND to KindName("Relay Leave Request", "43"),
            )
}
