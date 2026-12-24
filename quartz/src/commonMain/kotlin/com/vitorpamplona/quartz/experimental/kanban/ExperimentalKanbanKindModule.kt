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
package com.vitorpamplona.quartz.experimental.kanban

import com.vitorpamplona.quartz.experimental.kanban.board.KanbanBoardEvent
import com.vitorpamplona.quartz.experimental.kanban.board.UnrecognizedKind30301Event
import com.vitorpamplona.quartz.experimental.kanban.card.KanbanCardEvent
import com.vitorpamplona.quartz.experimental.kanban.card.UnrecognizedKind30302Event
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.kanban` for `KindRegistry`:
 * `KanbanBoardEvent` (30301), `KanbanCardEvent` (30302).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalKanbanKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(KanbanBoardEvent.KIND, KanbanCardEvent.KIND)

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
            KanbanBoardEvent.KIND -> {
                if (KanbanBoardEvent.isKanbanBoard(tags)) {
                    KanbanBoardEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30301Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            KanbanCardEvent.KIND -> {
                if (KanbanCardEvent.isKanbanCard(tags)) {
                    KanbanCardEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30302Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            KanbanBoardEvent.KIND -> KanbanBoardEvent("0", "0", 0L, emptyArray(), "", "")
            KanbanCardEvent.KIND -> KanbanCardEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 30301 / 30302 -- a Kanban board or card is found by its title; the description
                // qualifies it, as a list's does.
                is KanbanBoardEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is KanbanCardEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                // Kind 30301 is shared with WalletScrutiny build verifications and a planner app: the
                // label names the shape the kind is probed as.
                KanbanBoardEvent.KIND to KindName("Kanban Board", null),
                KanbanCardEvent.KIND to KindName("Kanban Card", null),
            )
}
