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
package com.vitorpamplona.quartz.nip53LiveActivities

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.clip.LiveActivitiesClipEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingRoomEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServersEvent
import com.vitorpamplona.quartz.nip53LiveActivities.presence.MeetingRoomPresenceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.raid.LiveActivitiesRaidEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip53LiveActivities` for `KindRegistry`:
 * `NestsServersEvent` (10112), `LiveActivitiesChatMessageEvent` (1311), `LiveActivitiesClipEvent`
 * (1313), `LiveActivitiesEvent` (30311), `LiveActivitiesRaidEvent` (1312), `MeetingRoomEvent`
 * (30313), `MeetingRoomPresenceEvent` (10312), `MeetingSpaceEvent` (30312).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip53LiveActivitiesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(NestsServersEvent.KIND, LiveActivitiesChatMessageEvent.KIND, LiveActivitiesClipEvent.KIND, LiveActivitiesEvent.KIND, LiveActivitiesRaidEvent.KIND, MeetingRoomEvent.KIND, MeetingRoomPresenceEvent.KIND, MeetingSpaceEvent.KIND)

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
            NestsServersEvent.KIND -> {
                NestsServersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesChatMessageEvent.KIND -> {
                LiveActivitiesChatMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesClipEvent.KIND -> {
                LiveActivitiesClipEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesEvent.KIND -> {
                LiveActivitiesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesRaidEvent.KIND -> {
                LiveActivitiesRaidEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingRoomEvent.KIND -> {
                MeetingRoomEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingRoomPresenceEvent.KIND -> {
                MeetingRoomPresenceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingSpaceEvent.KIND -> {
                MeetingSpaceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is LiveActivitiesClipEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is LiveActivitiesEvent -> {
                    tiers(event, event.title(), event.summary(), event.content, website = event.streaming())
                }

                // endpoint() is the `streaming` tag -- the same role
                // LiveActivitiesEvent.streaming() fills above.
                is MeetingSpaceEvent -> {
                    tiers(event, event.room(), event.summary(), event.content, website = event.endpoint())
                }

                is MeetingRoomEvent -> {
                    tiers(event, event.title(), event.summary(), null)
                }

                is LiveActivitiesChatMessageEvent -> {
                    tiers(event, null, null, event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                NestsServersEvent.KIND to KindName("Nests Servers", "53"),
                LiveActivitiesChatMessageEvent.KIND to KindName("Live Chats", "53"),
                LiveActivitiesEvent.KIND to KindName("Live Streams", "53"),
                MeetingRoomEvent.KIND to KindName("Meeting Room", "53"),
                MeetingRoomPresenceEvent.KIND to KindName("Room Presence", "53"),
                MeetingSpaceEvent.KIND to KindName("Meeting Space", "53"),
                LiveActivitiesRaidEvent.KIND to KindName("Live Raid", "53"),
                LiveActivitiesClipEvent.KIND to KindName("Live Clip", "53"),
            )
}
