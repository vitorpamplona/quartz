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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip60Cashu.history.CashuSpendingHistoryEvent
import com.vitorpamplona.quartz.nip60Cashu.quote.CashuMintQuoteEvent
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.fedimint.FedimintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.UnrecognizedKind38000Event

/**
 * The kinds of NIP-60, NIP-61 and NIP-87. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class CashuKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            CashuMintEvent.KIND,
            CashuMintQuoteEvent.KIND,
            CashuTokenEvent.KIND,
            CashuSpendingHistoryEvent.KIND,
            CashuWalletEvent.KIND,
            FedimintEvent.KIND,
            MintRecommendationEvent.KIND,
            NutzapEvent.KIND,
            NutzapInfoEvent.KIND,
        )

    override val claims: IntArray =
        intArrayOf(
            MintRecommendationEvent.KIND,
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
            CashuMintEvent.KIND -> {
                CashuMintEvent(id, pubKey, createdAt, tags, content, sig)
            }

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

            FedimintEvent.KIND -> {
                FedimintEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MintRecommendationEvent.KIND -> {
                UnrecognizedKind38000Event(id, pubKey, createdAt, tags, content, sig)
            }

            NutzapEvent.KIND -> {
                NutzapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NutzapInfoEvent.KIND -> {
                NutzapInfoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun claim(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            MintRecommendationEvent.KIND -> {
                when {
                    MintRecommendationEvent.isMintRecommendation(tags) -> MintRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            MintRecommendationEvent.KIND -> MintRecommendationEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            else -> null
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private const val PROBE_ID = "0"

        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    CashuMintQuoteEvent.KIND to KindName("Cashu Mint Quote", "60"),
                    CashuTokenEvent.KIND to KindName("Cashu Token", "60"),
                    CashuSpendingHistoryEvent.KIND to KindName("Cashu History", "60"),
                    NutzapEvent.KIND to KindName("Nutzap", "61"),
                    NutzapInfoEvent.KIND to KindName("Nutzap Info", "61"),
                    CashuWalletEvent.KIND to KindName("Cashu Wallet", "60"),
                    MintRecommendationEvent.KIND to KindName("Mint Recommendation", "87"),
                    CashuMintEvent.KIND to KindName("Cashu Mint", "87"),
                    FedimintEvent.KIND to KindName("Fedimint", "87"),
                )
        }
    }
}
