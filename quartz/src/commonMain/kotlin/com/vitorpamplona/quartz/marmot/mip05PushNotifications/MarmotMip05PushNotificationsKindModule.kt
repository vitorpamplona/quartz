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
package com.vitorpamplona.quartz.marmot.mip05PushNotifications

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.marmot.mip05PushNotifications` for `KindRegistry`:
 * `NotificationRequestEvent` (446), `TokenRequestEvent` (447), `TokenListEvent` (448),
 * `TokenRemovalEvent` (449).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object MarmotMip05PushNotificationsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(NotificationRequestEvent.KIND, TokenRequestEvent.KIND, TokenListEvent.KIND, TokenRemovalEvent.KIND)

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
            NotificationRequestEvent.KIND -> {
                NotificationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TokenRequestEvent.KIND -> {
                TokenRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TokenListEvent.KIND -> {
                TokenListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TokenRemovalEvent.KIND -> {
                TokenRemovalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                NotificationRequestEvent.KIND to KindName("MLS Notification Request", null),
                TokenRequestEvent.KIND to KindName("MLS Token Request", null),
                TokenListEvent.KIND to KindName("MLS Token List", null),
                TokenRemovalEvent.KIND to KindName("MLS Token Removal", null),
            )
}
