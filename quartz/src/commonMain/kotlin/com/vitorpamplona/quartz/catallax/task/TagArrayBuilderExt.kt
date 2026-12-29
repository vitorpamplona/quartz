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

import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.tags.ParticipantTag
import com.vitorpamplona.quartz.catallax.task.tags.CampaignTag
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTarget
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.catallax.task.tags.FundingTypeTag
import com.vitorpamplona.quartz.catallax.task.tags.PayoutTag
import com.vitorpamplona.quartz.catallax.task.tags.RateTag
import com.vitorpamplona.quartz.catallax.task.tags.SinceTag
import com.vitorpamplona.quartz.catallax.task.tags.TargetTag
import com.vitorpamplona.quartz.catallax.task.tags.TaskStatusTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.GoalTag
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplit
import com.vitorpamplona.quartz.nip75ZapGoals.tags.AmountTag

fun TagArrayBuilder<CatallaxTaskEvent>.taskStatus(status: CatallaxTaskStatus) = addUnique(TaskStatusTag.assemble(status))

fun TagArrayBuilder<CatallaxTaskEvent>.fundingType(type: CatallaxFundingType) = addUnique(FundingTypeTag.assemble(type))

fun TagArrayBuilder<CatallaxTaskEvent>.amountInSats(sats: Long) = addUnique(AmountTag.assemble(sats))

fun TagArrayBuilder<CatallaxTaskEvent>.zapGoal(goalId: HexKey) = addUnique(GoalTag.assemble(goalId))

/** A `p` for [role], in the draft's patron, arbiter, worker order, with the role in the fourth slot as rfp.land writes it. */
fun TagArrayBuilder<CatallaxTaskEvent>.participant(
    user: PTag,
    role: CatallaxRole,
) = add(ParticipantTag.assemble(user.pubKey, user.relayHint, role))

fun TagArrayBuilder<CatallaxTaskEvent>.target(target: CatallaxTarget) = addUnique(TargetTag.assemble(target))

fun TagArrayBuilder<CatallaxTaskEvent>.campaign(campaign: String) = addUnique(CampaignTag.assemble(campaign))

fun TagArrayBuilder<CatallaxTaskEvent>.rateInSats(sats: Long) = addUnique(RateTag.assemble(sats))

fun TagArrayBuilder<CatallaxTaskEvent>.payout(payout: String) = addUnique(PayoutTag.assemble(payout))

fun TagArrayBuilder<CatallaxTaskEvent>.since(timestamp: Long) = addUnique(SinceTag.assemble(timestamp))

/** A zap receipt (kind 9735) that funded the escrow: `["e", <id>, <relay>, "zap"]`, as the draft writes it. */
fun TagArrayBuilder<CatallaxTaskEvent>.fundingReceipt(
    receiptId: HexKey,
    relay: NormalizedRelayUrl? = null,
) = add(MarkedEventTag.assemble(receiptId, relay, MarkedEventTag.ZAP))

/**
 * Sends every zap on the task to its arbiter (a NIP-57 zap split of weight 1), so zapping the task
 * is how the patron, or a crowd, funds the escrow, and each receipt names the task it funds. The
 * draft only asks that the patron pay the arbiter and cite the receipt; this makes that payment
 * one a client can find on the task.
 */
fun TagArrayBuilder<CatallaxTaskEvent>.escrowToArbiter(arbiter: PTag) = zapSplit(ZapSplitSetup(arbiter.pubKey, arbiter.relayHint, 1.0))
