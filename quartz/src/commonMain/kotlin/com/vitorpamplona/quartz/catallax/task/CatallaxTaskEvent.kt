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
package com.vitorpamplona.quartz.catallax.task

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.isTaggedHash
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
 * A Catallax task proposal (kind 33401, addressable): work a patron offers to pay for, with an
 * arbiter who holds the escrow and judges the result. Catallax is an unmerged NIP
 * (nostr-protocol/nips#1714, "NIP-3400"); this follows the draft and what grantless.org,
 * canvasstr.org and Gleaner publish (relay.grantless.org, 2026-12-28).
 *
 * - `content` = `{"title", "description", "requirements", "deadline"}`, read leniently ([taskContent]).
 * - `p` in order: the patron, the arbiter, and the worker once one takes the task.
 * - `a` = the arbiter's service announcement (`33400:<arbiter>:<d>`).
 * - `amount` = the payment, in **sats** (a NIP-75 goal's `amount` is in millisats).
 * - `status` = [CatallaxTaskStatus]. `t` = categories, `r` = a web page about the task.
 * - `e` = the zap receipts that funded the escrow (marker `zap`).
 * - Not in the draft, written by the apps: `funding_type` ([CatallaxFundingType]) and `goal`, the
 *   NIP-75 zap goal (kind 9041) that crowdfunds the task. They also write `campaign`, `target`,
 *   `rate`, `payout` and `since`, which nothing documents and Quartz does not read yet.
 *
 * Kind 33401 is also NIP-101e's exercise template (POWR). `EventFactory` picks this class when
 * [isCatallaxTask] matches and the exercise template otherwise, since that one reads every tag as
 * optional.
 *
 * Searchable by its title, description and requirements.
 */
@Immutable
class CatallaxTaskEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    EventHintProvider,
    AddressHintProvider,
    SearchableEvent {
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var parsedContent: CatallaxTaskContent? = null

    /** The `content` JSON, parsed once; content that is not a JSON object reads as all nulls. */
    fun taskContent(): CatallaxTaskContent = parsedContent ?: CatallaxTaskContent.parse(content).also { parsedContent = it }

    fun title(): String? = taskContent().title

    fun description(): String? = taskContent().description

    fun requirements(): String? = taskContent().requirements

    /** When the work is due, in Unix seconds, if the patron set a deadline. */
    fun deadline(): Long? = taskContent().deadline

    fun status(): CatallaxTaskStatus? = tags.taskStatus()

    fun fundingType(): CatallaxFundingType? = tags.fundingType()

    /** What the task pays, in sats. */
    fun amountInSats(): Long? = tags.amountInSats()

    fun topics(): List<String> = tags.hashtags()

    /** A web page about the task (`r`). */
    fun url(): String? = tags.references().firstOrNull()

    /** The people named with `p`, in tag order: patron, arbiter, worker. */
    fun participants(): List<PTag> = tags.taggedUsers()

    fun participantKeys(): List<HexKey> = tags.taggedUserIds()

    /** Who pays for the task: the first `p`. */
    fun patron(): PTag? = participants().getOrNull(0)

    /** Who holds the escrow and judges the work: the second `p`. */
    fun arbiter(): PTag? = participants().getOrNull(1)

    /** Who took the task: the third `p`, once the task is in progress. */
    fun worker(): PTag? = participants().getOrNull(2)

    /** The arbiter's service announcement (kind 33400) the task is under. */
    fun arbiterService(): ATag? = tags.arbiterService()

    fun arbiterServiceAddressId(): String? = arbiterService()?.toTag()

    /** The zap receipts (kind 9735) that funded the escrow (`e`). */
    fun fundingReceiptIds(): List<HexKey> = tags.fastMapNotNull(ETag::parseId)

    /** The NIP-75 zap goal (kind 9041) crowdfunding the task (`goal`). */
    fun zapGoalId(): HexKey? = tags.zapGoalId()

    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    /** `PATRON`, `ARBITER`, `WORKER`: the `p` tags, in that order. */
    override fun linkedPubKeys() = participantKeys()

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    /** `GOAL`: the zap goal (`goal`); `FUNDED_BY`: the escrow's zap receipts (`e`). */
    override fun linkedEventIds(): List<HexKey> {
        val goal = zapGoalId() ?: return fundingReceiptIds()
        return listOf(goal) + fundingReceiptIds()
    }

    override fun addressHints() = tags.fastMapNotNull(ATag::parseAsHint)

    /** `ARBITER_SERVICE`: the arbiter's announcement (`a`, kind 33400). */
    override fun linkedAddressIds() = listOfNotNull(arbiterServiceAddressId())

    override fun indexableContent() = listOfNotNull(title(), description(), requirements()).joinToString("\n")

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(title())) return
        if (!visitor.visit(description())) return
        visitor.visit(requirements())
    }

    companion object {
        const val KIND = 33401
        const val ARBITER_SERVICE_KIND = "33400"
        const val CATALLAX_HASHTAG = "catallax"

        /**
         * Whether the tags are a Catallax task's rather than a NIP-101e exercise template's: a
         * known `status` or `funding_type`, or the `catallax` hashtag every app writes.
         */
        fun isCatallaxTask(tags: TagArray): Boolean = tags.hasTaskStatus() || tags.hasFundingType() || tags.isTaggedHash(CATALLAX_HASHTAG)

        /** A task proposal in the draft NIP's shape, tagged `catallax` as the apps do. */
        @OptIn(ExperimentalUuidApi::class)
        fun build(
            patron: PTag,
            title: String,
            amountInSats: Long,
            description: String? = null,
            requirements: String? = null,
            deadline: Long? = null,
            arbiter: PTag? = null,
            arbiterService: ATag? = null,
            status: CatallaxTaskStatus = CatallaxTaskStatus.PROPOSED,
            fundingType: CatallaxFundingType? = null,
            zapGoal: HexKey? = null,
            topics: List<String> = emptyList(),
            url: String? = null,
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<CatallaxTaskEvent>.() -> Unit = {},
        ) = eventTemplate<CatallaxTaskEvent>(KIND, CatallaxTaskContent.assemble(title, description, requirements, deadline), createdAt) {
            dTag(dTag)
            pTag(patron)
            arbiter?.let { pTag(it) }
            arbiterService?.let { aTag(it) }
            amountInSats(amountInSats)
            hashtags(listOf(CATALLAX_HASHTAG) + topics)
            taskStatus(status)
            fundingType?.let { fundingType(it) }
            zapGoal?.let { zapGoal(it) }
            url?.let { reference(it) }
            initializer()
        }
    }
}
