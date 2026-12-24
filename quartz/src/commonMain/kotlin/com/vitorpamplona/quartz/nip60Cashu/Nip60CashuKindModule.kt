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
package com.vitorpamplona.quartz.nip60Cashu

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip60Cashu.history.CashuSpendingHistoryEvent
import com.vitorpamplona.quartz.nip60Cashu.quote.CashuMintQuoteEvent
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip60Cashu` for `KindRegistry`:
 * `CashuMintQuoteEvent` (7374), `CashuTokenEvent` (7375), `CashuSpendingHistoryEvent` (7376),
 * `CashuWalletEvent` (17375).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip60CashuKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CashuMintQuoteEvent.KIND, CashuTokenEvent.KIND, CashuSpendingHistoryEvent.KIND, CashuWalletEvent.KIND)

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
            CashuMintQuoteEvent.KIND -> {
                CashuMintQuoteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CashuTokenEvent.KIND -> {
                CashuTokenEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CashuSpendingHistoryEvent.KIND -> {
                CashuSpendingHistoryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CashuWalletEvent.KIND -> {
                CashuWalletEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                CashuMintQuoteEvent.KIND to KindName("Cashu Mint Quote", "60"),
                CashuTokenEvent.KIND to KindName("Cashu Token", "60"),
                CashuSpendingHistoryEvent.KIND to KindName("Cashu History", "60"),
                CashuWalletEvent.KIND to KindName("Cashu Wallet", "60"),
            )
}
