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
package com.vitorpamplona.quartz.nip47WalletConnect

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip47WalletConnect` for `KindRegistry`:
 * `NwcRequestEvent` (23194), `NwcResponseEvent` (23195), `NwcInfoEvent` (13194),
 * `NwcNotificationEvent` (23197), `NwcNotificationEvent` (23196).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip47WalletConnectKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(NwcRequestEvent.KIND, NwcResponseEvent.KIND, NwcInfoEvent.KIND, NwcNotificationEvent.KIND, NwcNotificationEvent.LEGACY_KIND)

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
            NwcRequestEvent.KIND -> {
                NwcRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcResponseEvent.KIND -> {
                NwcResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcInfoEvent.KIND -> {
                NwcInfoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.LEGACY_KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                NwcRequestEvent.KIND to KindName("NWC Request", "47"),
                NwcResponseEvent.KIND to KindName("NWC Response", "47"),
                NwcInfoEvent.KIND to KindName("NWC Info", "47"),
                NwcNotificationEvent.KIND to KindName("NWC Notification", "47"),
                NwcNotificationEvent.LEGACY_KIND to KindName("NWC Notification (legacy NIP-04)", "47"),
            )
}
