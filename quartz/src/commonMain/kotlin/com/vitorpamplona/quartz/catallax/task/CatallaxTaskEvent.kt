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
import com.vitorpamplona.quartz.catallax.tags.CatallaxEventRef
import com.vitorpamplona.quartz.catallax.tags.CatallaxParticipant
import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.tags.eventIdsMarked
import com.vitorpamplona.quartz.catallax.tags.eventRefs
import com.vitorpamplona.quartz.catallax.tags.participant
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTarget
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNullTo
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.isTaggedHash
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUsers
import com.vitorpamplona.quartz.nip01Core.tags.references.ReferenceTag
import com.vitorpamplona.quartz.nip01Core.tags.references.reference
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplit
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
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
 * - `p`: the patron, the arbiter, and the worker once one takes the task. The draft names them by
 *   position; rfp.land also writes the role in the fourth slot (`["p", <key>, "", "patron"]`),
 *   which [patron], [arbiter] and [worker] read first.
 * - `a` = the arbiter's service announcement (`33400:<arbiter>:<d>`).
 * - `amount` = the payment, in **sats** (a NIP-75 goal's `amount` is in millisats).
 * - `status` = [CatallaxTaskStatus]. `t` = categories, `r` = a web page about the task.
 * - `e` = the zap receipts that funded the escrow (marker `zap`, or `nutzap`; canvasstr.org writes
 *   none). rfp.land also links its `bid`s and the `conclusion` this way.
 * - Not in the draft, written by the apps: `funding_type` ([CatallaxFundingType]); `goal`, the
 *   NIP-75 zap goal (kind 9041) that crowdfunds the task; and, on canvasstr.org's and Gleaner's
 *   curation campaigns, `target` (what workers add to, [target]), `campaign`, `rate`, `payout` and
 *   `since` (see `CurationTags`), which no app documents.
 *
 * Kind 33401 is also NIP-101e's exercise template (POWR) and onelasttab's game listing.
 * `EventFactory` picks this class when [isCatallaxTask] matches. Workers bid on a task with a
 * NIP-22 comment (`CatallaxBid`), and the patron moves it along with [update].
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

    /** The `p` for [role]: marked with it, or at the draft's position when no `p` is marked. */
    fun participant(role: CatallaxRole): CatallaxParticipant? = tags.participant(role)

    /** Who pays for the task. */
    fun patron(): PTag? = participant(CatallaxRole.PATRON)?.toPTag()

    /** Who holds the escrow and judges the work. */
    fun arbiter(): PTag? = participant(CatallaxRole.ARBITER)?.toPTag()

    /** Who took the task, once it is in progress. */
    fun worker(): PTag? = participant(CatallaxRole.WORKER)?.toPTag()

    /** The patron's key: the `p` in the patron's role, or the signer when no `p` names one. */
    fun patronKey(): HexKey = patron()?.pubKey ?: pubKey

    /**
     * The task's address under its patron, `33401:<patron>:<d>`, whoever signed this version. The
     * apps key a task by it: the arbiter and the worker publish their updates under the patron's
     * `d` with their own key ([latestAuthorized]), and bids, zaps and conclusions point at it.
     */
    fun patronAddress(): Address = Address(KIND, patronKey(), dTag())

    /** Whether the patron signed this version, rather than the arbiter or the worker. */
    fun isPatronsVersion(): Boolean = pubKey == patronKey()

    /** The arbiter's service announcement (kind 33400) the task is under. */
    fun arbiterService(): ATag? = tags.arbiterService()

    fun arbiterServiceAddressId(): String? = arbiterService()?.toTag()

    /** The payments that funded the escrow: `e` marked `zap` or `nutzap`, or unmarked. */
    fun fundingReceiptIds(): List<HexKey> = tags.eventIdsMarked(FUNDING_MARKERS)

    /** The bids workers made on the task (`e` marked `bid`, rfp.land). */
    fun bidIds(): List<HexKey> = tags.eventIdsMarked(BID_MARKERS)

    /** The task's conclusion (kind 3402) (`e` marked `conclusion`, rfp.land). */
    fun conclusionIds(): List<HexKey> = tags.eventIdsMarked(CONCLUSION_MARKERS)

    /** Every `e`, with the marker the app wrote. */
    fun eventRefs(): List<CatallaxEventRef> = tags.eventRefs()

    /** What a curation campaign asks workers to add to (`target`), such as a Brainstorm tag. */
    fun target(): CatallaxTarget? = tags.target()

    /** Every `target`: a campaign may name more than one (a list header and a tag, on canvasstr.org). */
    fun targets(): List<CatallaxTarget> = tags.targets()

    /** The campaign kind (`campaign`), `curation` in every task seen. */
    fun campaign(): String? = tags.campaign()

    /** What each accepted contribution pays, in sats (`rate`). */
    fun rateInSats(): Long? = tags.rateInSats()

    /** How contributions are paid (`payout`): `streaming`, as they are accepted. */
    fun payout(): String? = tags.payout()

    /** When contributions start to count, in Unix seconds (`since`). */
    fun since(): Long? = tags.since()

    /**
     * Whether a zap on this task pays its arbiter, and so funds the escrow: its zap splits all go
     * to the arbiter ([escrowToArbiter]), or it has none and the patron who signed it is also
     * its arbiter, as canvasstr.org's self-arbitrated campaigns are.
     */
    fun zapsFundEscrow(): Boolean {
        val arbiter = arbiter()?.pubKey ?: return false
        val splits = zapSplitSetup()
        if (splits.isEmpty()) return arbiter == pubKey
        return splits.all { it is ZapSplitSetup && it.pubKeyHex == arbiter }
    }

    /** The NIP-75 zap goal (kind 9041) crowdfunding the task (`goal`). */
    fun zapGoalId(): HexKey? = tags.zapGoalId()

    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    /** `PATRON`, `ARBITER`, `WORKER`: the `p` tags, in that order. */
    override fun linkedPubKeys() = participantKeys()

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    /**
     * `GOAL`: the zap goal (`goal`); `FUNDED_BY`, `BID`, `CONCLUSION`: the `e` tags by marker;
     * `TARGET`: the versions of the targets the task names.
     */
    override fun linkedEventIds(): List<HexKey> {
        val goal = zapGoalId()
        val refs = tags.eventRefs()
        val targets = targets()
        if (goal == null && refs.isEmpty() && targets.isEmpty()) return emptyList()
        val out = ArrayList<HexKey>(refs.size + targets.size + 1)
        goal?.let { out.add(it) }
        refs.forEach { out.add(it.eventId) }
        targets.forEach { target -> target.eventId?.let { out.add(it) } }
        return out
    }

    override fun addressHints(): List<AddressHint> {
        var out: ArrayList<AddressHint>? = null
        out = tags.fastMapNotNullTo(out, ATag::parseAsHint)
        targets().forEach { target ->
            val relay = target.relayHint ?: return@forEach
            out = (out ?: ArrayList(1)).apply { add(AddressHint(target.addressId(), relay)) }
        }
        return out ?: emptyList()
    }

    /** `ARBITER_SERVICE`: the arbiter's announcement (`a`, kind 33400); `TARGET`: what a campaign adds to. */
    override fun linkedAddressIds() = listOfNotNull(arbiterServiceAddressId()) + targets().map { it.addressId() }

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

        private val FUNDING_MARKERS = setOf(MarkedEventTag.ZAP, MarkedEventTag.NUTZAP, null)
        private val BID_MARKERS = setOf<String?>(MarkedEventTag.BID)
        private val CONCLUSION_MARKERS = setOf<String?>(MarkedEventTag.CONCLUSION)

        /**
         * Whether the tags are a Catallax task's rather than a NIP-101e exercise template's: a
         * known `status` or `funding_type`, or the `catallax` hashtag every app writes.
         */
        fun isCatallaxTask(tags: TagArray): Boolean = tags.hasTaskStatus() || tags.hasFundingType() || tags.isTaggedHash(CATALLAX_HASHTAG)

        /**
         * Whether [next] may replace [previous]: both are the same task (patron and `d`), and its
         * signer is the patron, or the arbiter or the worker that [previous] names. The apps let
         * the worker mark the task submitted and the arbiter mark it funded, take the worker off
         * or conclude it, each by publishing the task under the patron's `d` with their own key.
         *
         * Only the patron changes the terms. The arbiter's and the worker's versions keep the
         * patron, the arbiter, the content, the `amount`, the `goal`, the arbiter service, the
         * campaign `rate` and the zap splits. Another app may drop a field it does not read when
         * it republishes (grantless.org writes no `zap`), so a field may go, but not change or
         * appear. The arbiter may take the worker off but not name one; the worker may only leave.
         * The worker moves the task to in progress or submitted, or back to before work when it
         * leaves; the arbiter to anything but submitted.
         */
        fun canUpdate(
            previous: CatallaxTaskEvent,
            next: CatallaxTaskEvent,
        ): Boolean {
            val patron = previous.patronKey()
            if (next.patronKey() != patron || next.dTag() != previous.dTag()) return false
            if (next.pubKey == patron) return true

            val arbiter = previous.arbiter()?.pubKey
            val worker = previous.worker()?.pubKey
            val isArbiter = arbiter != null && next.pubKey == arbiter
            val isWorker = worker != null && next.pubKey == worker
            if (!isArbiter && !isWorker) return false
            if (next.arbiter()?.pubKey != arbiter) return false
            if (!keepsTerms(previous, next)) return false

            val nextWorker = next.worker()?.pubKey
            if (nextWorker != null && nextWorker != worker) return false

            val status = next.status()
            if (status == previous.status()) return true
            return when {
                isArbiter -> status != CatallaxTaskStatus.SUBMITTED
                nextWorker == null -> status == null || status in BEFORE_WORK
                else -> status == CatallaxTaskStatus.IN_PROGRESS || status == CatallaxTaskStatus.SUBMITTED
            }
        }

        private val BEFORE_WORK = setOf(CatallaxTaskStatus.PROPOSED, CatallaxTaskStatus.FUNDED, CatallaxTaskStatus.OPEN)

        /** Whether [next] keeps what [previous] offers and where its money goes, dropping a field at most. */
        private fun keepsTerms(
            previous: CatallaxTaskEvent,
            next: CatallaxTaskEvent,
        ): Boolean {
            fun <T> keptOrDropped(
                old: T?,
                new: T?,
            ) = new == null || new == old
            if (next.taskContent() != previous.taskContent()) return false
            if (!keptOrDropped(previous.amountInSats(), next.amountInSats())) return false
            if (!keptOrDropped(previous.zapGoalId(), next.zapGoalId())) return false
            if (!keptOrDropped(previous.arbiterService()?.toTag(), next.arbiterService()?.toTag())) return false
            if (!keptOrDropped(previous.rateInSats(), next.rateInSats())) return false
            val oldSplits = previous.zapSplitSetup().toSet()
            return next.zapSplitSetup().all { it in oldSplits }
        }

        /**
         * The version of the task at [task] (`33401:<patron>:<d>`) that counts, from the copies
         * its patron, arbiter and worker signed: starting from the patron's own, each newer copy
         * replaces it when [canUpdate] allows. Copies of other tasks are ignored. Null without
         * the patron's own copy, which is where the roles come from.
         */
        fun latestAuthorized(
            task: Address,
            versions: Iterable<CatallaxTaskEvent>,
        ): CatallaxTaskEvent? {
            val sorted = versions.filter { it.dTag() == task.dTag && it.patronKey() == task.pubKeyHex }.sortedBy { it.createdAt }
            var current: CatallaxTaskEvent? = null
            for (version in sorted) {
                val previous = current
                if (previous == null) {
                    if (version.pubKey == task.pubKeyHex) current = version
                } else if (version.createdAt >= previous.createdAt && canUpdate(previous, version)) {
                    current = version
                }
            }
            return current
        }

        /**
         * The next version of [current], the way the draft moves a task along: the patron
         * replaces it with the new status, the assigned worker and the zap receipts that funded
         * the escrow. Every tag this does not rewrite (a zap goal, another app's campaign tags) is
         * kept as it was, and so is every content field it does not change, another app's too.
         *
         * The `p` tags are rewritten in the draft's order (patron, arbiter, worker) with
         * rfp.land's role markers. Positional readers ignore the markers, so a task without an
         * arbiter gets its patron in the arbiter's slot when it gets a worker, and other `p` tags
         * are kept only once all three slots are taken. [worker] `null` unassigns. A new
         * [arbiter] drops the old one's service `a` unless [arbiterService] names one, and takes
         * over the escrow zap split at its weight; [topics] replaces the `t` tags (`catallax` is
         * always kept); a new [url] becomes the task's link, ahead of any other `r`.
         */
        fun update(
            current: CatallaxTaskEvent,
            title: String? = current.title(),
            description: String? = current.description(),
            requirements: String? = current.requirements(),
            deadline: Long? = current.deadline(),
            amountInSats: Long? = current.amountInSats(),
            status: CatallaxTaskStatus? = current.status(),
            arbiter: PTag? = current.arbiter(),
            arbiterService: ATag? = current.arbiterService()?.takeIf { arbiter?.pubKey == current.arbiter()?.pubKey },
            worker: PTag? = current.worker(),
            topics: List<String>? = null,
            url: String? = current.url(),
            addFundingReceipts: List<HexKey> = emptyList(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<CatallaxTaskEvent>.() -> Unit = {},
        ) = eventTemplate<CatallaxTaskEvent>(
            KIND,
            CatallaxTaskContent.update(current.content, current.taskContent(), title, description, requirements, deadline, current.dTag()),
            createdAt,
        ) {
            val patron = current.participant(CatallaxRole.PATRON)?.toPTag() ?: PTag(current.patronKey())
            val oldArbiter = current.arbiter()?.pubKey
            val arbiterChanged = arbiter?.pubKey != oldArbiter
            val roleKeys = setOfNotNull(patron.pubKey, oldArbiter, current.worker()?.pubKey)
            val known = current.fundingReceiptIds().toSet()
            val oldUrl = current.url()
            val urlChanged = url != oldUrl
            // Zaps that funded the old arbiter's escrow follow the task to the new one.
            val escrowSplit = oldArbiter?.let { old -> current.zapSplitSetup().firstOrNull { it is ZapSplitSetup && it.pubKeyHex == old } }

            participant(patron, CatallaxRole.PATRON)
            // The draft names the roles by position, so a worker needs an arbiter before it: a
            // task without one has its patron judge it, as the apps do.
            val arbiterSlot = arbiter ?: patron.takeIf { worker != null }
            arbiterSlot?.let { participant(it, CatallaxRole.ARBITER) }
            worker?.let { participant(it, CatallaxRole.WORKER) }
            val slotsTaken = worker != null

            current.tags.forEach { tag ->
                val name = tag.getOrNull(0) ?: return@forEach
                when {
                    // Rewritten below or above.
                    name == "status" || name == "amount" -> {}

                    name == "p" -> {
                        // A mention before an empty role slot would read as that role.
                        if (slotsTaken && tag.getOrNull(1) !in roleKeys) add(tag)
                    }

                    name == "t" && topics != null -> {}

                    ATag.isTaggedWithKind(tag, ARBITER_SERVICE_KIND) -> {}

                    name == "zap" && arbiterChanged && escrowSplit != null && tag.getOrNull(1) == oldArbiter -> {}

                    // Without a link, no other `r` may read as one.
                    name == "r" && urlChanged && (url == null || tag.getOrNull(1) == oldUrl) -> {}

                    else -> {
                        add(tag)
                    }
                }
            }

            arbiterService?.let { aTag(it) }
            if (arbiterChanged && escrowSplit != null && arbiter != null) {
                zapSplit(ZapSplitSetup(arbiter.pubKey, arbiter.relayHint, (escrowSplit as ZapSplitSetup).weight))
            }
            if (urlChanged) url?.let { addFirst(ReferenceTag.assemble(it)) }
            topics?.let { hashtags(listOf(CATALLAX_HASHTAG) + it.filter { topic -> topic != CATALLAX_HASHTAG }) }
            amountInSats?.let { amountInSats(it) }
            status?.let { taskStatus(it) }
            addFundingReceipts.distinct().filter { it !in known }.forEach { fundingReceipt(it) }
            initializer()
        }

        /**
         * The NIP-75 zap goal (kind 9041) that crowdfunds the task at [task], in the shape of the
         * draft's "Crowdfunding" section: the target in millisats, an `a` to the task, and a zap
         * split that sends every zap to [arbiter], who holds the escrow. Sign it first, then put
         * its id on the task ([build]'s `zapGoal`, with [CatallaxFundingType.CROWDFUNDING]).
         */
        fun crowdfundGoal(
            task: Address,
            title: String,
            amountInSats: Long,
            arbiter: PTag,
            relays: List<NormalizedRelayUrl>,
            closedAt: Long? = null,
            createdAt: Long = TimeUtils.now(),
        ) = ZapGoalEvent.build(
            description = "Crowdfunding goal for: $title",
            amount = amountInSats * 1000,
            relays = relays,
            closedAt = closedAt,
            summary = title,
            createdAt = createdAt,
        ) {
            aTag(ATag(task.kind, task.pubKeyHex, task.dTag, null))
            zapSplit(ZapSplitSetup(arbiter.pubKey, arbiter.relayHint, 1.0))
            alt("Crowdfunding goal for Catallax task: $title")
        }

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
            participant(patron, CatallaxRole.PATRON)
            arbiter?.let { participant(it, CatallaxRole.ARBITER) }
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
