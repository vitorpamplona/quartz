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
package com.vitorpamplona.quartz.nip5dNapplets

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip5dNapplets.named.NamedNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.root.RootNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip5dNapplets` for `KindRegistry`:
 * `NappletSnapshotEvent` (5129), `RootNappletEvent` (15129), `NamedNappletEvent` (35129).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip5dNappletsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(NappletSnapshotEvent.KIND, RootNappletEvent.KIND, NamedNappletEvent.KIND)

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
            NappletSnapshotEvent.KIND -> {
                NappletSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RootNappletEvent.KIND -> {
                RootNappletEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NamedNappletEvent.KIND -> {
                NamedNappletEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is RootNappletEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is NappletSnapshotEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is NamedNappletEvent -> {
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
                NappletSnapshotEvent.KIND to KindName("Napplet Snapshot", "5D"),
                RootNappletEvent.KIND to KindName("Napplet Root", "5D"),
                NamedNappletEvent.KIND to KindName("Napplet", "5D"),
            )
}
