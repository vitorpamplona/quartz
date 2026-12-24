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
package com.vitorpamplona.quartz.nip87Ecash

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.fedimint.FedimintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.UnrecognizedKind38000Event

/**
 * The event kinds of `com.vitorpamplona.quartz.nip87Ecash` for `KindRegistry`: `CashuMintEvent`
 * (38172), `FedimintEvent` (38173), `MintRecommendationEvent` (38000). On kinds other packages
 * own (38000) it builds its class when the tags are its shape.
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip87EcashKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CashuMintEvent.KIND, FedimintEvent.KIND, MintRecommendationEvent.KIND)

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

            FedimintEvent.KIND -> {
                FedimintEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MintRecommendationEvent.KIND -> {
                if (MintRecommendationEvent.isMintRecommendation(tags)) {
                    MintRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38000Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            else -> {
                null
            }
        }

    override val claims: IntArray get() = intArrayOf(MintRecommendationEvent.KIND)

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
                if (MintRecommendationEvent.isMintRecommendation(tags)) MintRecommendationEvent(id, pubKey, createdAt, tags, content, sig) else null
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            MintRecommendationEvent.KIND -> MintRecommendationEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                MintRecommendationEvent.KIND to KindName("Mint Recommendation", "87"),
                CashuMintEvent.KIND to KindName("Cashu Mint", "87"),
                FedimintEvent.KIND to KindName("Fedimint", "87"),
            )
}
