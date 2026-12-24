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
package com.vitorpamplona.quartz.experimental.predictionMarkets

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent

/**
 * The event kinds `com.vitorpamplona.quartz.experimental.predictionMarkets` shares with other
 * packages, for `KindRegistry`. On kinds other packages own (38000) it builds its class when the
 * tags are its shape.
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalPredictionMarketsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf()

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
            else -> {
                null
            }
        }

    override val claims: IntArray get() = intArrayOf(MintRecommendationEvent.KIND)

    override fun claimOrder(kind: Int): Int =
        when (kind) {
            MintRecommendationEvent.KIND -> 2
            else -> 0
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
                if (PredictionMarketEvent.isPredictionMarket(tags)) PredictionMarketEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 38000 (BAO Markets) -- the question is the title, the
                // outcome labels / resolution / cancel reason are short values
                // matched whole, and the social post is the body only when no
                // description supersedes it (see socialPost()).
                is PredictionMarketEvent -> {
                    tiers(
                        event,
                        listOf(event.title()),
                        listOf(event.description()) + event.outcomes() + listOf(event.resolution(), event.cancelReason()),
                        event.socialPost(),
                    )
                }

                else -> {
                    null
                }
            }
        }
}
