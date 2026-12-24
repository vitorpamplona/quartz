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
package com.vitorpamplona.quartz.buzz.moderation

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.moderation` for `KindRegistry`:
 * `ModerationBanEvent` (9040), `ModerationResolveReportEvent` (9044), `ModerationTimeoutEvent`
 * (9042), `ModerationUntimeoutEvent` (9043), `ProductFeedbackEvent` (42000).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzModerationKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ModerationBanEvent.KIND, ModerationResolveReportEvent.KIND, ModerationTimeoutEvent.KIND, ModerationUntimeoutEvent.KIND, ProductFeedbackEvent.KIND)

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
            ModerationBanEvent.KIND -> {
                ModerationBanEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationResolveReportEvent.KIND -> {
                ModerationResolveReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationTimeoutEvent.KIND -> {
                ModerationTimeoutEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationUntimeoutEvent.KIND -> {
                ModerationUntimeoutEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductFeedbackEvent.KIND -> {
                ProductFeedbackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ModerationBanEvent.KIND to KindName("Moderation Ban", null),
                ModerationTimeoutEvent.KIND to KindName("Moderation Timeout", null),
                ModerationUntimeoutEvent.KIND to KindName("Moderation Untimeout", null),
                ModerationResolveReportEvent.KIND to KindName("Moderation Resolve Report", null),
                ProductFeedbackEvent.KIND to KindName("Product Feedback", null),
            )
}
