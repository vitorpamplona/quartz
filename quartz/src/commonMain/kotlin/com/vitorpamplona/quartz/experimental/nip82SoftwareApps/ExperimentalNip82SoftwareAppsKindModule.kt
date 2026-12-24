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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.nip82SoftwareApps` for
 * `KindRegistry`: `AppCatalogRelayListEvent` (10067), `SoftwareApplicationEvent` (32267),
 * `SoftwareAssetEvent` (3063).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalNip82SoftwareAppsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AppCatalogRelayListEvent.KIND, SoftwareApplicationEvent.KIND, SoftwareAssetEvent.KIND)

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
            AppCatalogRelayListEvent.KIND -> {
                AppCatalogRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SoftwareApplicationEvent.KIND -> {
                SoftwareApplicationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SoftwareAssetEvent.KIND -> {
                SoftwareAssetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is SoftwareApplicationEvent -> {
                    tiers(event, listOf(event.name()), listOf(event.summary()), event.content, websites = listOf(event.url(), event.repository()))
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                SoftwareAssetEvent.KIND to KindName("Software Asset", "82"),
                AppCatalogRelayListEvent.KIND to KindName("App Catalog Relays", "82"),
                SoftwareApplicationEvent.KIND to KindName("Software Application", "82"),
            )
}
