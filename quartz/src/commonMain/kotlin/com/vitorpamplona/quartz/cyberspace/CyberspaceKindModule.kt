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
package com.vitorpamplona.quartz.cyberspace

import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoAvatarEvent
import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoObjectEvent
import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoShardEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.cyberspace` for `KindRegistry`:
 * `CyberspaceBagEvent` (33330), `SnoObjectEvent` (33331), `SnoAvatarEvent` (11333),
 * `SnoShardEvent` (3330).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object CyberspaceKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CyberspaceBagEvent.KIND, SnoObjectEvent.KIND, SnoAvatarEvent.KIND, SnoShardEvent.KIND)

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
            CyberspaceBagEvent.KIND -> {
                CyberspaceBagEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoObjectEvent.KIND -> {
                SnoObjectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoAvatarEvent.KIND -> {
                SnoAvatarEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoShardEvent.KIND -> {
                SnoShardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 11333/33331 -- the `name` tag is the shape's only human
                // text; the content is SNO geometry JSON.
                is SnoAvatarEvent -> {
                    tiers(event, event.nameTag(), null, null)
                }

                is SnoObjectEvent -> {
                    tiers(event, event.nameTag(), null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                SnoShardEvent.KIND to KindName("SNO Shard", null),
                SnoAvatarEvent.KIND to KindName("SNO Avatar", null),
                CyberspaceBagEvent.KIND to KindName("Cyberspace Bag", null),
                SnoObjectEvent.KIND to KindName("SNO Object", null),
            )
}
