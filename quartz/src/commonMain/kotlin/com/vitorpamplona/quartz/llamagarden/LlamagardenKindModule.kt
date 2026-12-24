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
package com.vitorpamplona.quartz.llamagarden

import com.vitorpamplona.quartz.drss.eventList.DrssEventListEvent
import com.vitorpamplona.quartz.drss.feedList.DrssFeedListEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.llamagarden.modelRequest.ModelRequestEvent
import com.vitorpamplona.quartz.llamagarden.modelRequest.UnrecognizedKind30103Event
import com.vitorpamplona.quartz.llamagarden.release.ClientReleaseEvent
import com.vitorpamplona.quartz.llamagarden.seederRequest.SeederRequestEvent
import com.vitorpamplona.quartz.llamagarden.torrent.ModelTorrentEvent
import com.vitorpamplona.quartz.llamagarden.torrent.UnrecognizedKind30099Event
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.llamagarden` for `KindRegistry`:
 * `ModelTorrentEvent` (30099), `ModelRequestEvent` (30103). On kinds other packages own (30100,
 * 30102) it builds its class when the tags are its shape.
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object LlamagardenKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ModelTorrentEvent.KIND, ModelRequestEvent.KIND)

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
            ModelTorrentEvent.KIND -> {
                if (ModelTorrentEvent.isModelTorrent(tags)) {
                    ModelTorrentEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30099Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ModelRequestEvent.KIND -> {
                if (ModelRequestEvent.isModelRequest(tags)) {
                    ModelRequestEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30103Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            else -> {
                null
            }
        }

    override val claims: IntArray get() = intArrayOf(DrssFeedListEvent.KIND, DrssEventListEvent.KIND)

    override fun claimOrder(kind: Int): Int =
        when (kind) {
            DrssFeedListEvent.KIND -> 1
            DrssEventListEvent.KIND -> 1
            else -> 0
        }

    override fun claim(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            DrssFeedListEvent.KIND -> {
                if (ClientReleaseEvent.isClientRelease(tags)) ClientReleaseEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            DrssEventListEvent.KIND -> {
                if (SeederRequestEvent.isSeederRequest(tags)) SeederRequestEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            ModelTorrentEvent.KIND -> ModelTorrentEvent("0", "0", 0L, emptyArray(), "", "")
            ModelRequestEvent.KIND -> ModelRequestEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is ModelTorrentEvent -> {
                    // A user submission's title is its name: list it once, and nothing twice across tiers.
                    val primary = listOfNotNull(event.title(), event.name()).distinct()
                    val secondary = listOfNotNull(event.modelName(), event.repoId(), event.baseModel(), event.lab(), event.quantDev(), event.quantDetail()).distinct() - primary.toSet()
                    tiers(event, primary, secondary, null)
                }

                is ModelRequestEvent -> {
                    tiers(event, listOf(event.name()), emptyList(), null, websites = event.links())
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                // llama.garden's model-torrent kinds. 30099 and 30103 are shared with other apps; its
                // releases (30100) and seeder requests (30102) share drss's numbers, named above.
                ModelTorrentEvent.KIND to KindName("Model Torrent", null),
                ModelRequestEvent.KIND to KindName("Model Request", null),
            )
}
