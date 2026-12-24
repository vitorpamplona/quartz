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
package com.vitorpamplona.quartz.experimental.birdstar

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.birdstar` for `KindRegistry`:
 * `BirdDetectionEvent` (2473), `BirdexEvent` (12473).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalBirdstarKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(BirdDetectionEvent.KIND, BirdexEvent.KIND)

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
            BirdDetectionEvent.KIND -> {
                BirdDetectionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BirdexEvent.KIND -> {
                BirdexEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 2473 -- a sighting IS its species, under both names: the
                // scientific one from the `n` tag and the vernacular one
                // commonName() parses out of the `alt`. The `alt` itself still
                // goes to the summary tier whole. It is usually just Birdstar's
                // boilerplate wrapper around those two names ("Bird detection:
                // <Common> (<Scientific>)"), so this repeats them in a second
                // role -- but only commonName()'s PREFIX match decides that the
                // alt is boilerplate, and a publisher can write anything after
                // the parenthetical. Dropping the alt on a prefix match lost that
                // tail from every role, which is precisely the drift against
                // indexableContent() this file exists to prevent: the repeat
                // costs a duplicate in the weakest role, the drop cost recall.
                is BirdDetectionEvent -> {
                    tiers(event, listOf(event.speciesName(), event.commonName()), listOf(event.summary()), null)
                }

                // kind 12473 is a life LIST, not a sighting: its species names are
                // an unbounded collection, so they sit in the secondary tier with
                // a torrent's file names rather than claiming the title band once
                // per bird.
                is BirdexEvent -> {
                    tiers(event, emptyList(), listOf(event.summary()) + event.speciesNames(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                BirdexEvent.KIND to KindName("Birdex", null),
                BirdDetectionEvent.KIND to KindName("Bird Detection", null),
            )
}
