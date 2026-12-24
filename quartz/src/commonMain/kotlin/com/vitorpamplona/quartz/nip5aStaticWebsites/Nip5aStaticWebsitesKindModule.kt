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
package com.vitorpamplona.quartz.nip5aStaticWebsites

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip5aStaticWebsites` for `KindRegistry`:
 * `NamedSiteEvent` (35128), `RootSiteEvent` (15128), `SiteSnapshotEvent` (5128).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip5aStaticWebsitesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(NamedSiteEvent.KIND, RootSiteEvent.KIND, SiteSnapshotEvent.KIND)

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
            NamedSiteEvent.KIND -> {
                NamedSiteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RootSiteEvent.KIND -> {
                RootSiteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SiteSnapshotEvent.KIND -> {
                SiteSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // A site's `source` tag is the URL its files were published
                // from -- the same affiliation role a repo's homepage fills.
                is NamedSiteEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is RootSiteEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is SiteSnapshotEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                SiteSnapshotEvent.KIND to KindName("Website Snapshot", "5A"),
                RootSiteEvent.KIND to KindName("Website Root", "5A"),
                NamedSiteEvent.KIND to KindName("Website", "5A"),
            )
}
