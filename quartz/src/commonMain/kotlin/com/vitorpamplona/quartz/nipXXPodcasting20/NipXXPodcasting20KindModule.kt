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
package com.vitorpamplona.quartz.nipXXPodcasting20

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.UnrecognizedKind30054Event
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nipXXPodcasting20` for `KindRegistry`:
 * `Podcasting20EpisodeEvent` (30054), `Podcasting20TrailerEvent` (30055). On kinds other packages
 * own (30054) it builds its class when the tags are its shape.
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object NipXXPodcasting20KindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(Podcasting20EpisodeEvent.KIND, Podcasting20TrailerEvent.KIND)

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
            Podcasting20EpisodeEvent.KIND -> {
                if (Podcasting20EpisodeEvent.isPodcastEpisode(tags)) {
                    Podcasting20EpisodeEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30054Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            Podcasting20TrailerEvent.KIND -> {
                Podcasting20TrailerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val claims: IntArray get() = intArrayOf(Podcasting20EpisodeEvent.KIND)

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
            Podcasting20EpisodeEvent.KIND -> {
                if (Podcasting20EpisodeEvent.isPodcastEpisode(tags)) Podcasting20EpisodeEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            Podcasting20EpisodeEvent.KIND -> Podcasting20EpisodeEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 30054/30055 -- the Podcasting 2.0 pair carries the same
                // title/description shape kind 54 does and was falling through:
                // an episode title indexed as body text. topics() is hashtags()
                // under another name, so the funnel carries it once. Host/guest
                // names and soundbite titles are short keywords beside the
                // description, like a music track's artist and album.
                is Podcasting20EpisodeEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.description()) + event.personNames() + event.soundbiteTitles(), event.content)
                }

                is Podcasting20TrailerEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                Podcasting20EpisodeEvent.KIND to KindName("Podcast Episode (Podcasting 2.0)", null),
                Podcasting20TrailerEvent.KIND to KindName("Podcast Trailer (Podcasting 2.0)", null),
            )
}
