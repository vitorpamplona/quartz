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

import com.vitorpamplona.quartz.catallax.task.tags.CampaignTag
import com.vitorpamplona.quartz.catallax.task.tags.FundingTypeTag
import com.vitorpamplona.quartz.catallax.task.tags.PayoutTag
import com.vitorpamplona.quartz.catallax.task.tags.RateTag
import com.vitorpamplona.quartz.catallax.task.tags.SinceTag
import com.vitorpamplona.quartz.catallax.task.tags.TargetTag
import com.vitorpamplona.quartz.catallax.task.tags.TaskStatusTag
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.GoalTag
import com.vitorpamplona.quartz.nip75ZapGoals.tags.AmountTag

fun TagArray.taskStatus() = fastFirstNotNullOfOrNull(TaskStatusTag::parse)

fun TagArray.fundingType() = fastFirstNotNullOfOrNull(FundingTypeTag::parse)

fun TagArray.amountInSats() = fastFirstNotNullOfOrNull(AmountTag::parse)

fun TagArray.zapGoalId() = fastFirstNotNullOfOrNull(GoalTag::parseId)

fun TagArray.arbiterService() = fastFirstNotNullOfOrNull { ATag.parseIfOfKind(it, CatallaxTaskEvent.ARBITER_SERVICE_KIND) }

fun TagArray.hasTaskStatus() = fastAny { TaskStatusTag.parse(it) != null }

fun TagArray.hasFundingType() = fastAny { FundingTypeTag.parse(it) != null }

fun TagArray.target() = fastFirstNotNullOfOrNull(TargetTag::parse)

fun TagArray.targets() = fastMapNotNull(TargetTag::parse)

fun TagArray.campaign() = fastFirstNotNullOfOrNull(CampaignTag::parse)

fun TagArray.rateInSats() = fastFirstNotNullOfOrNull(RateTag::parse)

fun TagArray.payout() = fastFirstNotNullOfOrNull(PayoutTag::parse)

fun TagArray.since() = fastFirstNotNullOfOrNull(SinceTag::parse)
