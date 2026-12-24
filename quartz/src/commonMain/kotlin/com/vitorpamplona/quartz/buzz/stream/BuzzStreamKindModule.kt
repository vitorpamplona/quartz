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
package com.vitorpamplona.quartz.buzz.stream

import com.vitorpamplona.quartz.buzz.stream.sidecars.ChannelSummaryEvent
import com.vitorpamplona.quartz.buzz.stream.sidecars.PresenceSnapshotEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.stream` for `KindRegistry`: `CanvasEvent`
 * (40100), `StreamMessageBookmarkedEvent` (40005), `StreamMessageDiffEvent` (40008),
 * `StreamMessageEditEvent` (40003), `StreamMessagePinnedEvent` (40004),
 * `StreamMessageScheduledEvent` (40006), `StreamMessageV2Event` (40002), `StreamReminderEvent`
 * (40007), `SystemMessageEvent` (40099), `ChannelSummaryEvent` (40901), `PresenceSnapshotEvent`
 * (40902).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzStreamKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CanvasEvent.KIND, StreamMessageBookmarkedEvent.KIND, StreamMessageDiffEvent.KIND, StreamMessageEditEvent.KIND, StreamMessagePinnedEvent.KIND, StreamMessageScheduledEvent.KIND, StreamMessageV2Event.KIND, StreamReminderEvent.KIND, SystemMessageEvent.KIND, ChannelSummaryEvent.KIND, PresenceSnapshotEvent.KIND)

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
            CanvasEvent.KIND -> {
                CanvasEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageBookmarkedEvent.KIND -> {
                StreamMessageBookmarkedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageDiffEvent.KIND -> {
                StreamMessageDiffEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageEditEvent.KIND -> {
                StreamMessageEditEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessagePinnedEvent.KIND -> {
                StreamMessagePinnedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageScheduledEvent.KIND -> {
                StreamMessageScheduledEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageV2Event.KIND -> {
                StreamMessageV2Event(id, pubKey, createdAt, tags, content, sig)
            }

            StreamReminderEvent.KIND -> {
                StreamReminderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SystemMessageEvent.KIND -> {
                SystemMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelSummaryEvent.KIND -> {
                ChannelSummaryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PresenceSnapshotEvent.KIND -> {
                PresenceSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is ChannelSummaryEvent -> {
                    event.summary()?.let { tiers(event, listOf(it.name), listOf(it.about, it.topic, it.purpose), null) } ?: tiers(event, null, null, null)
                }

                // kind 40008 -- the body is a unified diff; only the summary is indexed.
                is StreamMessageDiffEvent -> {
                    tiers(event, null, event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ChannelSummaryEvent.KIND to KindName("Channel Summary", null),
                PresenceSnapshotEvent.KIND to KindName("Presence Snapshot", null),
                StreamMessageV2Event.KIND to KindName("Stream Message v2", null),
                StreamMessageEditEvent.KIND to KindName("Stream Message Edit", null),
                StreamMessagePinnedEvent.KIND to KindName("Stream Message Pinned", null),
                StreamMessageBookmarkedEvent.KIND to KindName("Stream Message Bookmarked", null),
                StreamMessageScheduledEvent.KIND to KindName("Stream Message Scheduled", null),
                StreamReminderEvent.KIND to KindName("Stream Reminder", null),
                StreamMessageDiffEvent.KIND to KindName("Stream Message Diff", null),
                SystemMessageEvent.KIND to KindName("System Message", null),
                CanvasEvent.KIND to KindName("Canvas", null),
            )
}
