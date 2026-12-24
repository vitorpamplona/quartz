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
package com.vitorpamplona.quartz.experimental.citations

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.citations` for `KindRegistry`:
 * `ExternalCitationEvent` (31), `HardcopyCitationEvent` (32), `PromptCitationEvent` (33).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalCitationsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ExternalCitationEvent.KIND, HardcopyCitationEvent.KIND, PromptCitationEvent.KIND)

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
            ExternalCitationEvent.KIND -> {
                ExternalCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HardcopyCitationEvent.KIND -> {
                HardcopyCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PromptCitationEvent.KIND -> {
                PromptCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 31/32/33 -- what the source is called is the title band;
                // the bibliographic names (author, editor, publisher, container,
                // model) are the keywords beside the citer's summary; the
                // citer's note is the body. Subclasses before the base.
                is HardcopyCitationEvent -> {
                    tiers(
                        event,
                        listOf(event.title(), event.chapterTitle()),
                        listOf(event.summary(), event.author(), event.editor(), event.publishedIn(), event.publishedBy()),
                        event.content,
                    )
                }

                is PromptCitationEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary(), event.author(), event.publishedBy(), event.llm()), event.content)
                }

                is CitationEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary(), event.author(), event.publishedBy()), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ExternalCitationEvent.KIND to KindName("Citation (Web)", null),
                HardcopyCitationEvent.KIND to KindName("Citation (Print)", null),
                PromptCitationEvent.KIND to KindName("Citation (Prompt)", null),
            )
}
