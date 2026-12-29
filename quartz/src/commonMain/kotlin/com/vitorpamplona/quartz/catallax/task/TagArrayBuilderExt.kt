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

import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.catallax.task.tags.FundingTypeTag
import com.vitorpamplona.quartz.catallax.task.tags.TaskStatusTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.GoalTag
import com.vitorpamplona.quartz.nip75ZapGoals.tags.AmountTag

fun TagArrayBuilder<CatallaxTaskEvent>.taskStatus(status: CatallaxTaskStatus) = addUnique(TaskStatusTag.assemble(status))

fun TagArrayBuilder<CatallaxTaskEvent>.fundingType(type: CatallaxFundingType) = addUnique(FundingTypeTag.assemble(type))

fun TagArrayBuilder<CatallaxTaskEvent>.amountInSats(sats: Long) = addUnique(AmountTag.assemble(sats))

fun TagArrayBuilder<CatallaxTaskEvent>.zapGoal(goalId: HexKey) = addUnique(GoalTag.assemble(goalId))
