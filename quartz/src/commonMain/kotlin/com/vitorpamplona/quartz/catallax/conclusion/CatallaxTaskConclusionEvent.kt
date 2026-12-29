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
package com.vitorpamplona.quartz.catallax.conclusion

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxContribution
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.tags.CatallaxEventRef
import com.vitorpamplona.quartz.catallax.tags.CatallaxParticipant
import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.tags.eventIdsMarked
import com.vitorpamplona.quartz.catallax.tags.eventRefs
import com.vitorpamplona.quartz.catallax.tags.participant
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNullTo
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Catallax task conclusion (kind 3402): the arbiter's ruling on a task (kind 33401), and the
 * record of the payout. Catallax is an unmerged NIP (nostr-protocol/nips#1714); this follows the
 * draft and what canvasstr.org, Gleaner and rfp.land publish (relay.grantless.org, 2026-12-29).
 *
 * - `content` = `{"resolution_details": "..."}` ([resolutionDetails]).
 * - `resolution` = [CatallaxResolution]. `a` = the task ([task]).
 * - `p`: the patron, the arbiter and the worker, by position or by rfp.land's role marker, as on
 *   the task ([participant]).
 * - `e`, unmarked: the payout's zap receipts and the task version it settles
 *   ([referencedEventIds]).
 * - Curation campaigns (canvasstr.org, Gleaner): `contribution`, what the worker added
 *   ([contribution]), with its version as an `e` marked `contribution`; `campaign_final`, set on
 *   the conclusion that closes the campaign.
 * - rfp.land: `payment` (`dry-run` on its demos) and `amount`, what was paid, in sats.
 *
 * Kind 3402 is also used by wot-pay for payment requests. `EventFactory` picks this class when
 * [isCatallaxConclusion] matches and [UnrecognizedKind3402Event] otherwise.
 *
 * Not searchable: the details are a line of the arbiter's notes, empty on most conclusions, and
 * the task carries the words.
 */
@Immutable
class CatallaxTaskConclusionEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    EventHintProvider,
    AddressHintProvider {
    /** The arbiter's notes on the ruling, if any. */
    fun resolutionDetails(): String? = CatallaxConclusionContent.parseDetails(content)

    fun resolution(): CatallaxResolution? = tags.resolution()

    /** The task this concludes (`a`, kind 33401). */
    fun task(): ATag? = tags.concludedTask()

    fun taskAddressId(): String? = task()?.toTag()

    /** The `p` for [role]: marked with it, or at the draft's position when no `p` is marked. */
    fun participant(role: CatallaxRole): CatallaxParticipant? = tags.participant(role)

    fun patron(): PTag? = participant(CatallaxRole.PATRON)?.toPTag()

    fun arbiter(): PTag? = participant(CatallaxRole.ARBITER)?.toPTag()

    fun worker(): PTag? = participant(CatallaxRole.WORKER)?.toPTag()

    fun participantKeys(): List<HexKey> = tags.taggedUserIds()

    /** The unmarked `e` tags: the payout's zap receipts and the task version it settles. */
    fun referencedEventIds(): List<HexKey> = tags.eventIdsMarked(UNMARKED)

    /** The version of the contribution being paid for (`e` marked `contribution`). */
    fun contributionVersionIds(): List<HexKey> = tags.eventIdsMarked(CONTRIBUTION_MARKERS)

    /** Every `e`, with the marker the app wrote. */
    fun eventRefs(): List<CatallaxEventRef> = tags.eventRefs()

    /** What the worker added for a curation campaign (`contribution`). */
    fun contribution(): CatallaxContribution? = tags.contribution()

    /** How the worker was paid (`payment`), as written. */
    fun payment(): String? = tags.payment()

    /** What was paid, in sats (`amount`). */
    fun paidInSats(): Long? = tags.paidInSats()

    /** Whether this closes a curation campaign for good (`campaign_final`). */
    fun isCampaignFinal(): Boolean = tags.isCampaignFinal()

    fun topics(): List<String> = tags.hashtags()

    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    /** `PATRON`, `ARBITER`, `WORKER`: the `p` tags. */
    override fun linkedPubKeys() = participantKeys()

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    /** `PAYOUT` and `TASK_VERSION`: the unmarked `e`; `CONTRIBUTION`: the one marked so. */
    override fun linkedEventIds() = eventRefs().map { it.eventId }

    override fun addressHints(): List<AddressHint> {
        var out: ArrayList<AddressHint>? = null
        out = tags.fastMapNotNullTo(out, ATag::parseAsHint)
        val contribution = contribution()
        val relay = contribution?.relayHint ?: return out ?: emptyList()
        return (out ?: ArrayList(1)).apply { add(AddressHint(contribution.addressId(), relay)) }
    }

    /** `TASK`: the task (`a`); `CONTRIBUTION`: what the worker added. */
    override fun linkedAddressIds() = listOfNotNull(taskAddressId(), contribution()?.addressId())

    companion object {
        const val KIND = 3402

        private val UNMARKED = setOf<String?>(null)
        private val CONTRIBUTION_MARKERS = setOf<String?>(MarkedEventTag.CONTRIBUTION)

        /** Whether the tags are a Catallax conclusion's: a known `resolution`, or an `a` to a task. */
        fun isCatallaxConclusion(tags: TagArray): Boolean = tags.hasResolution() || tags.hasConcludedTask()

        /** A conclusion in the draft's shape, tagged `catallax` as the apps do. */
        fun build(
            task: ATag,
            resolution: CatallaxResolution,
            patron: PTag,
            arbiter: PTag,
            worker: PTag? = null,
            details: String? = null,
            payoutReceiptIds: List<HexKey> = emptyList(),
            taskVersionId: HexKey? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<CatallaxTaskConclusionEvent>.() -> Unit = {},
        ) = eventTemplate<CatallaxTaskConclusionEvent>(KIND, CatallaxConclusionContent.assemble(details), createdAt) {
            // The draft's order, which the apps read by position: the payout first, then the task.
            payoutReceiptIds.forEach { eventRef(it) }
            taskVersionId?.let { eventRef(it) }
            participant(patron, CatallaxRole.PATRON)
            participant(arbiter, CatallaxRole.ARBITER)
            worker?.let { participant(it, CatallaxRole.WORKER) }
            resolution(resolution)
            aTag(task)
            hashtags(listOf(CATALLAX_HASHTAG))
            initializer()
        }

        private const val CATALLAX_HASHTAG = "catallax"
    }
}
