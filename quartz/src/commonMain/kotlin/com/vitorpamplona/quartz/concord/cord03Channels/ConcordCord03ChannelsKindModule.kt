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
package com.vitorpamplona.quartz.concord.cord03Channels

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.concord.cord03Channels` for `KindRegistry`:
 * `ConcordChatEditEvent` (3302), `ConcordTimerNoticeEvent` (1740), `ConcordSealPageEvent` (3321).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ConcordCord03ChannelsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ConcordChatEditEvent.KIND, ConcordTimerNoticeEvent.KIND, ConcordSealPageEvent.KIND)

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
            ConcordChatEditEvent.KIND -> {
                ConcordChatEditEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordTimerNoticeEvent.KIND -> {
                ConcordTimerNoticeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordSealPageEvent.KIND -> {
                ConcordSealPageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ConcordTimerNoticeEvent.KIND to KindName("Concord Timer Notice", null),
                ConcordChatEditEvent.KIND to KindName("Concord Chat Edit", null),
                ConcordSealPageEvent.KIND to KindName("Concord Seal Page", null),
            )
}
