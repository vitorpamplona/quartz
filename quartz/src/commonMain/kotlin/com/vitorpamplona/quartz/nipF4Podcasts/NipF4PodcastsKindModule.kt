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
package com.vitorpamplona.quartz.nipF4Podcasts

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nipF4Podcasts.authored.AuthoredPodcastsEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.favorites.FavoritePodcastsListEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nipF4Podcasts` for `KindRegistry`:
 * `PodcastMetadataEvent` (10154), `PodcastEpisodeEvent` (54), `AuthoredPodcastsEvent` (10064),
 * `FavoritePodcastsListEvent` (10054).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object NipF4PodcastsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(PodcastMetadataEvent.KIND, PodcastEpisodeEvent.KIND, AuthoredPodcastsEvent.KIND, FavoritePodcastsListEvent.KIND)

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
            PodcastMetadataEvent.KIND -> {
                PodcastMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PodcastEpisodeEvent.KIND -> {
                PodcastEpisodeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AuthoredPodcastsEvent.KIND -> {
                AuthoredPodcastsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoritePodcastsListEvent.KIND -> {
                FavoritePodcastsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is PodcastEpisodeEvent -> {
                    tiers(event, event.title(), event.description(), event.content)
                }

                is PodcastMetadataEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.description()), null, websites = event.websites())
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                PodcastEpisodeEvent.KIND to KindName("Podcast Episode", "F4"),
                PodcastMetadataEvent.KIND to KindName("Podcast Show", "F4"),
                AuthoredPodcastsEvent.KIND to KindName("Authored Podcasts", "F4"),
                FavoritePodcastsListEvent.KIND to KindName("Favorite Podcasts", "F4"),
            )
}
