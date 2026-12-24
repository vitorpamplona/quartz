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
package com.vitorpamplona.quartz.nip71Video

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip71Video.textTrack.TextTrackEvent
import com.vitorpamplona.quartz.nip71Video.views.VideoViewEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip71Video` for `KindRegistry`:
 * `AddressableNormalVideoEvent` (34235), `AddressableShortVideoEvent` (34236), `TextTrackEvent`
 * (39307), `VideoViewEvent` (22236), `VideoNormalEvent` (21), `VideoShortEvent` (22).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip71VideoKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AddressableNormalVideoEvent.KIND, AddressableShortVideoEvent.KIND, TextTrackEvent.KIND, VideoViewEvent.KIND, VideoNormalEvent.KIND, VideoShortEvent.KIND)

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
            AddressableNormalVideoEvent.KIND -> {
                AddressableNormalVideoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableShortVideoEvent.KIND -> {
                AddressableShortVideoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TextTrackEvent.KIND -> {
                TextTrackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoViewEvent.KIND -> {
                VideoViewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoNormalEvent.KIND -> {
                VideoNormalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoShortEvent.KIND -> {
                VideoShortEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // NIP-71 chapter (`segment`) titles are headings inside the video:
                // keywords beside the title, like a torrent's file names.
                is RegularVideoEvent -> {
                    tiers(event, listOf(event.title()), event.segmentTitles(), event.content)
                }

                is AddressableVideoEvent -> {
                    tiers(event, listOf(event.title()), event.segmentTitles(), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                AddressableNormalVideoEvent.KIND to KindName("Video (Repl)", "71"),
                AddressableShortVideoEvent.KIND to KindName("Shorts (Repl)", "71"),
                VideoNormalEvent.KIND to KindName("Video", "71"),
                VideoShortEvent.KIND to KindName("Shorts", "71"),
                TextTrackEvent.KIND to KindName("Video Subtitles", null),
                VideoViewEvent.KIND to KindName("Video Views", null),
            )
}
