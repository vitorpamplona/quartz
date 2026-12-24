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
package com.vitorpamplona.quartz.experimental.interactiveStories

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.interactiveStories` for
 * `KindRegistry`: `InteractiveStoryPrologueEvent` (30296), `InteractiveStorySceneEvent` (30297),
 * `InteractiveStoryReadingStateEvent` (30298).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalInteractiveStoriesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(InteractiveStoryPrologueEvent.KIND, InteractiveStorySceneEvent.KIND, InteractiveStoryReadingStateEvent.KIND)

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
            InteractiveStoryPrologueEvent.KIND -> {
                InteractiveStoryPrologueEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InteractiveStorySceneEvent.KIND -> {
                InteractiveStorySceneEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InteractiveStoryReadingStateEvent.KIND -> {
                InteractiveStoryReadingStateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 30296/30297 -- the option labels are the choices a reader
                // picks between: short answer-like values, so they sit in the
                // secondary tier unjoined, as poll options do.
                is InteractiveStoryBaseEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary()) + event.optionLabels(), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                InteractiveStoryPrologueEvent.KIND to KindName("Adventure Prologue", null),
                InteractiveStorySceneEvent.KIND to KindName("Adventure Scene", null),
                InteractiveStoryReadingStateEvent.KIND to KindName("Adventure Reading", null),
            )
}
