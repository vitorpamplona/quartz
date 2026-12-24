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
package com.vitorpamplona.quartz.nip29RelayGroups

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.CreateGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.DeleteGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupCreateInviteEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupPutUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupUpdatePinListEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip29RelayGroups` for `KindRegistry`:
 * `GroupPutUserEvent` (9000), `GroupRemoveUserEvent` (9001), `GroupEditMetadataEvent` (9002),
 * `GroupDeleteEventEvent` (9005), `CreateGroupEvent` (9007), `DeleteGroupEvent` (9008),
 * `GroupCreateInviteEvent` (9009), `GroupJoinRequestEvent` (9021), `GroupLeaveRequestEvent`
 * (9022), `GroupMetadataEvent` (39000), `GroupAdminsEvent` (39001), `GroupMembersEvent` (39002),
 * `GroupRolesEvent` (39003), `GroupParticipantsEvent` (39004), `GroupPinnedEvent` (39005),
 * `GroupUpdatePinListEvent` (9010).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip29RelayGroupsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(GroupPutUserEvent.KIND, GroupRemoveUserEvent.KIND, GroupEditMetadataEvent.KIND, GroupDeleteEventEvent.KIND, CreateGroupEvent.KIND, DeleteGroupEvent.KIND, GroupCreateInviteEvent.KIND, GroupJoinRequestEvent.KIND, GroupLeaveRequestEvent.KIND, GroupMetadataEvent.KIND, GroupAdminsEvent.KIND, GroupMembersEvent.KIND, GroupRolesEvent.KIND, GroupParticipantsEvent.KIND, GroupPinnedEvent.KIND, GroupUpdatePinListEvent.KIND)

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
            GroupPutUserEvent.KIND -> {
                GroupPutUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupRemoveUserEvent.KIND -> {
                GroupRemoveUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupEditMetadataEvent.KIND -> {
                GroupEditMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupDeleteEventEvent.KIND -> {
                GroupDeleteEventEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CreateGroupEvent.KIND -> {
                CreateGroupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DeleteGroupEvent.KIND -> {
                DeleteGroupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupCreateInviteEvent.KIND -> {
                GroupCreateInviteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupJoinRequestEvent.KIND -> {
                GroupJoinRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupLeaveRequestEvent.KIND -> {
                GroupLeaveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupMetadataEvent.KIND -> {
                GroupMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupAdminsEvent.KIND -> {
                GroupAdminsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupMembersEvent.KIND -> {
                GroupMembersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupRolesEvent.KIND -> {
                GroupRolesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupParticipantsEvent.KIND -> {
                GroupParticipantsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupPinnedEvent.KIND -> {
                GroupPinnedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupUpdatePinListEvent.KIND -> {
                GroupUpdatePinListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is GroupMetadataEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 9002 edits the very metadata kind 39000 publishes, so it
                // splits the same way -- it was the only half of the pair falling
                // through. Its hashtags() is `t`, carried once by the funnel.
                is GroupEditMetadataEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 9007 -- the create carries the same name/about pair (Buzz requires it).
                is CreateGroupEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 39003 -- role names and their descriptions are short keyword-like values.
                is GroupRolesEvent -> {
                    tiers(event, emptyList(), event.roles().flatMap { listOf(it.name, it.description) }, null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                GroupPutUserEvent.KIND to KindName("Group Put User", "29"),
                GroupRemoveUserEvent.KIND to KindName("Group Remove User", "29"),
                GroupEditMetadataEvent.KIND to KindName("Group Edit Metadata", "29"),
                GroupDeleteEventEvent.KIND to KindName("Group Delete Event", "29"),
                CreateGroupEvent.KIND to KindName("Group Create", "29"),
                DeleteGroupEvent.KIND to KindName("Group Delete", "29"),
                GroupCreateInviteEvent.KIND to KindName("Group Create Invite", "29"),
                GroupJoinRequestEvent.KIND to KindName("Group Join Request", "29"),
                GroupLeaveRequestEvent.KIND to KindName("Group Leave Request", "29"),
                GroupMetadataEvent.KIND to KindName("Group Metadata", "29"),
                GroupAdminsEvent.KIND to KindName("Group Admins", "29"),
                GroupMembersEvent.KIND to KindName("Group Members", "29"),
                GroupRolesEvent.KIND to KindName("Group Roles", "29"),
                GroupParticipantsEvent.KIND to KindName("Group Participants", "29"),
                GroupUpdatePinListEvent.KIND to KindName("Group Update Pin List", "29"),
                GroupPinnedEvent.KIND to KindName("Group Pinned", "29"),
            )
}
