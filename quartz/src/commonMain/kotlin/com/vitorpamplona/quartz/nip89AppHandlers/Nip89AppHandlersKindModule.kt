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
package com.vitorpamplona.quartz.nip89AppHandlers

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip89AppHandlers` for `KindRegistry`:
 * `AppDefinitionEvent` (31990), `AppRecommendationEvent` (31989).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip89AppHandlersKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AppDefinitionEvent.KIND, AppRecommendationEvent.KIND)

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
            AppDefinitionEvent.KIND -> {
                AppDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppRecommendationEvent.KIND -> {
                AppRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 31990 — the app handler's metadata IS a UserMetadata clone,
                // so route it through the kind-0 profile fields: an app's
                // @-handle and site get the same treatment a person's do.
                is AppDefinitionEvent -> {
                    val md = event.appMetaData()
                    if (md == null) {
                        IndexableFields.Profile()
                    } else {
                        IndexableFields.Profile(
                            // Per NIP-24 the deprecated `username` folds into `name`.
                            name = clean(md.name ?: md.username),
                            displayName = clean(md.displayName),
                            about = clean(md.about),
                            nip05 = clean(md.nip05),
                            lud16 = clean(md.lud16),
                            website = clean(md.website),
                        )
                    }
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                AppDefinitionEvent.KIND to KindName("Apps", "89"),
                AppRecommendationEvent.KIND to KindName("App Recommendations", "89"),
            )
}
