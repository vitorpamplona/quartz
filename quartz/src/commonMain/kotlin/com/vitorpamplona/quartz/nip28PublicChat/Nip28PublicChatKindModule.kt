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
package com.vitorpamplona.quartz.nip28PublicChat

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelHideMessageEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMuteUserEvent
import com.vitorpamplona.quartz.nip28PublicChat.list.PublicChatListEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip28PublicChat` for `KindRegistry`:
 * `ChannelCreateEvent` (40), `ChannelHideMessageEvent` (43), `PublicChatListEvent` (10005),
 * `ChannelMessageEvent` (42), `ChannelMetadataEvent` (41), `ChannelMuteUserEvent` (44).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip28PublicChatKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ChannelCreateEvent.KIND, ChannelHideMessageEvent.KIND, PublicChatListEvent.KIND, ChannelMessageEvent.KIND, ChannelMetadataEvent.KIND, ChannelMuteUserEvent.KIND)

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
            ChannelCreateEvent.KIND -> {
                ChannelCreateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelHideMessageEvent.KIND -> {
                ChannelHideMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PublicChatListEvent.KIND -> {
                PublicChatListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMessageEvent.KIND -> {
                ChannelMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMetadataEvent.KIND -> {
                ChannelMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMuteUserEvent.KIND -> {
                ChannelMuteUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is ChannelCreateEvent -> {
                    event.channelInfo().let { tiers(event, it.name, it.about, null) }
                }

                is ChannelMetadataEvent -> {
                    event.channelInfo().let { tiers(event, it.name, it.about, null) }
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ChannelCreateEvent.KIND to KindName("Channel Definition", "28"),
                ChannelHideMessageEvent.KIND to KindName("Channel Hide Msg", "28"),
                PublicChatListEvent.KIND to KindName("Channel List", "28"),
                ChannelMessageEvent.KIND to KindName("Channel Message", "28"),
                ChannelMetadataEvent.KIND to KindName("Channel Metadata", "28"),
                ChannelMuteUserEvent.KIND to KindName("Channel Mute User", "28"),
            )
}
