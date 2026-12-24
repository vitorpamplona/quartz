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
package com.vitorpamplona.quartz.nip54Wiki

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip54Wiki` for `KindRegistry`:
 * `WikiMergeRequestEvent` (818), `WikiMergeAcceptanceEvent` (819), `WikiRedirectEvent` (30819),
 * `WikiArticleEvent` (30818).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip54WikiKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(WikiMergeRequestEvent.KIND, WikiMergeAcceptanceEvent.KIND, WikiRedirectEvent.KIND, WikiArticleEvent.KIND)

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
            WikiMergeRequestEvent.KIND -> {
                WikiMergeRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiMergeAcceptanceEvent.KIND -> {
                WikiMergeAcceptanceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiRedirectEvent.KIND -> {
                WikiRedirectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiArticleEvent.KIND -> {
                WikiArticleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is WikiArticleEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                WikiArticleEvent.KIND to KindName("Wiki", "54"),
                WikiMergeRequestEvent.KIND to KindName("Wiki Merge Request", "54"),
                WikiMergeAcceptanceEvent.KIND to KindName("Wiki Merge Accepted", null),
                WikiRedirectEvent.KIND to KindName("Wiki Redirect", "54"),
            )
}
