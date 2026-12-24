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
package com.vitorpamplona.quartz.experimental.attestations

import com.vitorpamplona.quartz.experimental.attestations.attestation.AttestationEvent
import com.vitorpamplona.quartz.experimental.attestations.proficiency.AttestorProficiencyEvent
import com.vitorpamplona.quartz.experimental.attestations.recommendation.AttestorRecommendationEvent
import com.vitorpamplona.quartz.experimental.attestations.request.AttestationRequestEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.attestations` for `KindRegistry`:
 * `AttestationEvent` (31871), `AttestationRequestEvent` (31872), `AttestorRecommendationEvent`
 * (31873), `AttestorProficiencyEvent` (11871).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalAttestationsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AttestationEvent.KIND, AttestationRequestEvent.KIND, AttestorRecommendationEvent.KIND, AttestorProficiencyEvent.KIND)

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
            AttestationEvent.KIND -> {
                AttestationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestationRequestEvent.KIND -> {
                AttestationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestorRecommendationEvent.KIND -> {
                AttestorRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestorProficiencyEvent.KIND -> {
                AttestorProficiencyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                AttestationEvent.KIND to KindName("Attestation", null),
                AttestationRequestEvent.KIND to KindName("Attestation Request", null),
                AttestorRecommendationEvent.KIND to KindName("Attestor Recommendation", null),
                AttestorProficiencyEvent.KIND to KindName("Attestor Proficiency", null),
            )
}
