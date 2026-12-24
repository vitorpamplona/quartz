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
package com.vitorpamplona.quartz.drss

import com.vitorpamplona.quartz.drss.eventList.DrssEventListEvent
import com.vitorpamplona.quartz.drss.eventList.UnrecognizedKind30102Event
import com.vitorpamplona.quartz.drss.feedList.DrssFeedListEvent
import com.vitorpamplona.quartz.drss.feedList.UnrecognizedKind30100Event
import com.vitorpamplona.quartz.drss.listFolder.DrssListFolderEvent
import com.vitorpamplona.quartz.drss.listFolder.UnrecognizedKind30101Event
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressAppDataEvent
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceFolderEvent
import com.vitorpamplona.quartz.drss.provenance.UnrecognizedKind30104Event
import com.vitorpamplona.quartz.drss.provenance.UnrecognizedKind31985Event
import com.vitorpamplona.quartz.drss.readWriteLists.DrssReadWriteListsEvent
import com.vitorpamplona.quartz.drss.show.DrssShowEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.drss` for `KindRegistry`: `DrssFeedListEvent`
 * (30100), `DrssListFolderEvent` (30101), `DrssEventListEvent` (30102),
 * `DrssProvenanceFolderEvent` (30104), `DrssProvenanceEvent` (31985), `DrssShowEvent` (31341). On
 * kinds other packages own (30078, 30100, 30102, 30054) it builds its class when the tags are its
 * shape.
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object DrssKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(DrssFeedListEvent.KIND, DrssListFolderEvent.KIND, DrssEventListEvent.KIND, DrssProvenanceFolderEvent.KIND, DrssProvenanceEvent.KIND, DrssShowEvent.KIND)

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
            DrssFeedListEvent.KIND -> {
                if (DrssFeedListEvent.isFeedList(tags, content)) {
                    DrssFeedListEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30100Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssListFolderEvent.KIND -> {
                if (DrssListFolderEvent.isListFolder(tags)) {
                    DrssListFolderEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30101Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssEventListEvent.KIND -> {
                if (DrssEventListEvent.isEventList(tags)) {
                    DrssEventListEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30102Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssProvenanceFolderEvent.KIND -> {
                if (DrssProvenanceFolderEvent.isProvenanceFolder(tags)) {
                    DrssProvenanceFolderEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30104Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssProvenanceEvent.KIND -> {
                if (DrssProvenanceEvent.isProvenance(tags)) {
                    DrssProvenanceEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind31985Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssShowEvent.KIND -> {
                DrssShowEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val claims: IntArray get() = intArrayOf(AppSpecificDataEvent.KIND, DrssFeedListEvent.KIND, DrssEventListEvent.KIND, Podcasting20EpisodeEvent.KIND)

    override fun claimOrder(kind: Int): Int =
        when (kind) {
            AppSpecificDataEvent.KIND -> 0
            DrssFeedListEvent.KIND -> 0
            DrssEventListEvent.KIND -> 0
            Podcasting20EpisodeEvent.KIND -> 1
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
            AppSpecificDataEvent.KIND -> {
                when {
                    DrssListenProgressAppDataEvent.isListenProgress(tags) -> DrssListenProgressAppDataEvent(id, pubKey, createdAt, tags, content, sig)
                    DrssReadWriteListsEvent.isReadWriteLists(tags) -> DrssReadWriteListsEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            DrssFeedListEvent.KIND -> {
                if (DrssFeedListEvent.isFeedList(tags, content)) DrssFeedListEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            DrssEventListEvent.KIND -> {
                if (DrssEventListEvent.isEventList(tags)) DrssEventListEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            Podcasting20EpisodeEvent.KIND -> {
                if (DrssListenProgressEvent.isListenProgress(tags)) DrssListenProgressEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            DrssFeedListEvent.KIND -> DrssFeedListEvent("0", "0", 0L, emptyArray(), "", "")
            DrssListFolderEvent.KIND -> DrssListFolderEvent("0", "0", 0L, emptyArray(), "", "")
            DrssEventListEvent.KIND -> DrssEventListEvent("0", "0", 0L, emptyArray(), "", "")
            DrssProvenanceFolderEvent.KIND -> DrssProvenanceFolderEvent("0", "0", 0L, emptyArray(), "", "")
            DrssProvenanceEvent.KIND -> DrssProvenanceEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // drss.io's reader: its folders and lists are named like the NIP-51 sets they hold, a
                // feed list's feed titles are its keywords, a show is found by name, and a provenance
                // record is the reader's note about where a feed came from.
                is DrssListFolderEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is DrssEventListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is DrssProvenanceFolderEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is DrssFeedListEvent -> {
                    tiers(event, listOf(event.title()), event.feedTitles(), null)
                }

                is DrssShowEvent -> {
                    tiers(event, event.showName(), null, null)
                }

                is DrssProvenanceEvent -> {
                    tiers(event, null, null, event.note(), website = event.source())
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                // drss.io's reader kinds. 30100, 30101, 30102, 30104 and 31985 are shared with other apps: the
                // label names the drss shape the kind is probed as.
                DrssFeedListEvent.KIND to KindName("DRSS Feed List", null),
                DrssListFolderEvent.KIND to KindName("DRSS List Folder", null),
                DrssEventListEvent.KIND to KindName("DRSS Event List", null),
                DrssProvenanceFolderEvent.KIND to KindName("DRSS Provenance Folder", null),
                DrssProvenanceEvent.KIND to KindName("DRSS Provenance", null),
                DrssShowEvent.KIND to KindName("DRSS Podcast Show", null),
            )
}
