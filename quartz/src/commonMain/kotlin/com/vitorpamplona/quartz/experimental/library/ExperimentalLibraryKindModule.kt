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
package com.vitorpamplona.quartz.experimental.library

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.library` for `KindRegistry`:
 * `LearningResourceEvent` (30142), `BookshelfDirectoryEvent` (30045), `BlossomPieceIndexEvent`
 * (32176).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalLibraryKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(LearningResourceEvent.KIND, BookshelfDirectoryEvent.KIND, BlossomPieceIndexEvent.KIND)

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
            LearningResourceEvent.KIND -> {
                LearningResourceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookshelfDirectoryEvent.KIND -> {
                BookshelfDirectoryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlossomPieceIndexEvent.KIND -> {
                BlossomPieceIndexEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 30142 -- both vocabularies' names are titles; descriptions,
                // the author and the facet labels (subjects, types, levels) are
                // the keywords that qualify it.
                is LearningResourceEvent -> {
                    tiers(
                        event,
                        listOf(event.title(), event.alternateTitle()),
                        listOf(event.summary(), event.alternateSummary(), event.author()) + event.facetLabels(),
                        event.content,
                    )
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                LearningResourceEvent.KIND to KindName("Learning Resource", null),
                BookshelfDirectoryEvent.KIND to KindName("Directory", null),
                BlossomPieceIndexEvent.KIND to KindName("Blossom Piece Index", null),
            )
}
