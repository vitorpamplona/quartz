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
package com.vitorpamplona.quartz.buzz.iaIdentityArchival

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.iaIdentityArchival` for `KindRegistry`:
 * `ArchiveRequestEvent` (9035), `ArchivedIdentitiesListEvent` (13535), `ArchivedIdentityEvent`
 * (8002), `UnarchiveRequestEvent` (9036), `UnarchivedIdentityEvent` (8003).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzIaIdentityArchivalKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ArchiveRequestEvent.KIND, ArchivedIdentitiesListEvent.KIND, ArchivedIdentityEvent.KIND, UnarchiveRequestEvent.KIND, UnarchivedIdentityEvent.KIND)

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
            ArchiveRequestEvent.KIND -> {
                ArchiveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArchivedIdentitiesListEvent.KIND -> {
                ArchivedIdentitiesListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArchivedIdentityEvent.KIND -> {
                ArchivedIdentityEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UnarchiveRequestEvent.KIND -> {
                UnarchiveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UnarchivedIdentityEvent.KIND -> {
                UnarchivedIdentityEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ArchivedIdentityEvent.KIND to KindName("Archived Identity", null),
                UnarchivedIdentityEvent.KIND to KindName("Unarchived Identity", null),
                ArchiveRequestEvent.KIND to KindName("Archive Request", null),
                UnarchiveRequestEvent.KIND to KindName("Unarchive Request", null),
                ArchivedIdentitiesListEvent.KIND to KindName("Archived Identities List", null),
            )
}
