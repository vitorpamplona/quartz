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
package com.vitorpamplona.quartz.catallax.arbiter

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUsers
import com.vitorpamplona.quartz.nip01Core.tags.references.reference
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.Volatile
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * A Catallax arbiter announcement (kind 33400, addressable): a service that holds a task's escrow
 * and judges the work, and what it charges. Catallax is an unmerged NIP
 * (nostr-protocol/nips#1714); this follows the draft and what grantless.org and rfp.land publish
 * (relay.grantless.org, 2026-12-29).
 *
 * - `content` = `{"name", "about", "policy_text", "policy_url"}`, read leniently ([arbiterContent]).
 * - `p` = the arbiter. `t` = the categories it judges. `r` = a web page about the service.
 * - `fee_type` ([CatallaxFeeType]) and `fee_amount`: sats when flat ([flatFeeInSats]), a fraction
 *   from 0 to 1 when a percentage ([feeFraction]). `min_amount` and `max_amount` bound the tasks
 *   it takes, in sats.
 *
 * Tasks (kind 33401) name the service they are under with an `a`. Searchable by name, about and
 * policy.
 */
@Immutable
class CatallaxArbiterEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    SearchableEvent {
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var parsedContent: CatallaxArbiterContent? = null

    /** The `content` JSON, parsed once; content that is not a JSON object reads as all nulls. */
    fun arbiterContent(): CatallaxArbiterContent = parsedContent ?: CatallaxArbiterContent.parse(content).also { parsedContent = it }

    fun name(): String? = arbiterContent().name

    fun about(): String? = arbiterContent().about

    fun policyText(): String? = arbiterContent().policyText

    fun policyUrl(): String? = arbiterContent().policyUrl

    /** The arbiter (`p`), when it names one. */
    fun arbiter(): PTag? = tags.taggedUsers().firstOrNull()

    fun arbiterKeys(): List<HexKey> = tags.taggedUserIds()

    fun topics(): List<String> = tags.hashtags()

    /** A web page about the service (`r`). */
    fun url(): String? = tags.references().firstOrNull()

    fun feeType(): CatallaxFeeType? = tags.feeType()

    /** `fee_amount` as written; read it with [flatFeeInSats] or [feeFraction]. */
    fun feeAmount(): String? = tags.feeAmount()

    /** The fee in sats, when the fee is flat. */
    fun flatFeeInSats(): Long? = if (feeType() == CatallaxFeeType.FLAT) feeAmount()?.toLongOrNull()?.takeIf { it >= 0 } else null

    /** The share of the task's payment, from 0 to 1, when the fee is a percentage. */
    fun feeFraction(): Double? = if (feeType() == CatallaxFeeType.PERCENTAGE) feeAmount()?.toDoubleOrNull()?.takeIf { it in 0.0..1.0 } else null

    /**
     * The arbiter's fee on a task of [amountInSats], in sats, rounded down and never more than
     * the task; null when the fee is unreadable. The draft does not say who pays it: Canvasstr
     * (and Amethyst) take it out of the escrow, so the worker gets the rest; the reference client
     * pays it on top.
     */
    fun feeInSats(amountInSats: Long): Long? {
        val fee =
            when (feeType()) {
                CatallaxFeeType.FLAT -> flatFeeInSats()
                CatallaxFeeType.PERCENTAGE -> feeFraction()?.let { (amountInSats * it).toLong() }
                null -> null
            } ?: return null
        return fee.coerceIn(0, amountInSats.coerceAtLeast(0))
    }

    fun minAmountInSats(): Long? = tags.minAmountInSats()

    fun maxAmountInSats(): Long? = tags.maxAmountInSats()

    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    /** `ARBITER`: the arbiter the service belongs to (`p`). */
    override fun linkedPubKeys() = arbiterKeys()

    override fun indexableContent() = listOfNotNull(name(), about(), policyText()).joinToString("\n")

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(name())) return
        if (!visitor.visit(about())) return
        visitor.visit(policyText())
    }

    companion object {
        const val KIND = 33400

        /** An arbiter announcement in the draft's shape, tagged `catallax` as the apps do. */
        @OptIn(ExperimentalUuidApi::class)
        fun build(
            arbiter: PTag,
            name: String,
            feeType: CatallaxFeeType,
            feeAmount: String,
            about: String? = null,
            policyText: String? = null,
            policyUrl: String? = null,
            minAmountInSats: Long? = null,
            maxAmountInSats: Long? = null,
            topics: List<String> = emptyList(),
            url: String? = null,
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<CatallaxArbiterEvent>.() -> Unit = {},
        ) = eventTemplate<CatallaxArbiterEvent>(KIND, CatallaxArbiterContent.assemble(name, about, policyText, policyUrl), createdAt) {
            dTag(dTag)
            pTag(arbiter)
            hashtags(listOf(CATALLAX_HASHTAG) + topics)
            feeType(feeType)
            feeAmount(feeAmount)
            minAmountInSats?.let { minAmountInSats(it) }
            maxAmountInSats?.let { maxAmountInSats(it) }
            url?.let { reference(it) }
            initializer()
        }

        private const val CATALLAX_HASHTAG = "catallax"
    }
}
