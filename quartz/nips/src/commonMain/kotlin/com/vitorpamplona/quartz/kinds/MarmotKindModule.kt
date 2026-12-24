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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.LegacyKeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip02Welcome.WelcomeEvent
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.GroupEvent
import com.vitorpamplona.quartz.marmot.mip05PushNotifications.NotificationRequestEvent
import com.vitorpamplona.quartz.marmot.mip05PushNotifications.TokenListEvent
import com.vitorpamplona.quartz.marmot.mip05PushNotifications.TokenRemovalEvent
import com.vitorpamplona.quartz.marmot.mip05PushNotifications.TokenRequestEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The kinds of Marmot (MLS over Nostr). Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class MarmotKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            KeyPackageEvent.KIND,
            KeyPackageRelayListEvent.KIND,
            LegacyKeyPackageEvent.KIND,
            WelcomeEvent.KIND,
            GroupEvent.KIND,
            NotificationRequestEvent.KIND,
            TokenRequestEvent.KIND,
            TokenListEvent.KIND,
            TokenRemovalEvent.KIND,
        )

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
            KeyPackageEvent.KIND -> {
                KeyPackageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            KeyPackageRelayListEvent.KIND -> {
                KeyPackageRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LegacyKeyPackageEvent.KIND -> {
                LegacyKeyPackageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WelcomeEvent.KIND -> {
                WelcomeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupEvent.KIND -> {
                GroupEvent(id, pubKey, createdAt, tags, content, sig)
            }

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

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    LegacyKeyPackageEvent.KIND to KindName("MLS KeyPackage (Legacy)", null),
                    WelcomeEvent.KIND to KindName("MLS Welcome", null),
                    GroupEvent.KIND to KindName("MLS Group Message", null),
                    NotificationRequestEvent.KIND to KindName("MLS Notification Request", null),
                    TokenRequestEvent.KIND to KindName("MLS Token Request", null),
                    TokenListEvent.KIND to KindName("MLS Token List", null),
                    TokenRemovalEvent.KIND to KindName("MLS Token Removal", null),
                    KeyPackageRelayListEvent.KIND to KindName("MLS KeyPackage Relays", null),
                    KeyPackageEvent.KIND to KindName("MLS KeyPackage", null),
                )
        }
    }
}
