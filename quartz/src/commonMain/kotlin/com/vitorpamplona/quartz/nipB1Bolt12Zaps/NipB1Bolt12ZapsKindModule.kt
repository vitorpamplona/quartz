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
package com.vitorpamplona.quartz.nipB1Bolt12Zaps

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.intent.Bolt12ZapIntentEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nipB1Bolt12Zaps` for `KindRegistry`:
 * `Bolt12ZapEvent` (9736), `Bolt12ZapIntentEvent` (9737), `Bolt12OfferListEvent` (10058).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object NipB1Bolt12ZapsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(Bolt12ZapEvent.KIND, Bolt12ZapIntentEvent.KIND, Bolt12OfferListEvent.KIND)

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
            Bolt12ZapEvent.KIND -> {
                Bolt12ZapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Bolt12ZapIntentEvent.KIND -> {
                Bolt12ZapIntentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Bolt12OfferListEvent.KIND -> {
                Bolt12OfferListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                Bolt12ZapEvent.KIND to KindName("Bolt12 Zap", "B1"),
                Bolt12OfferListEvent.KIND to KindName("Bolt12 Offers", "B1"),
                Bolt12ZapIntentEvent.KIND to KindName("BOLT12 Zap Intent", null),
            )
}
