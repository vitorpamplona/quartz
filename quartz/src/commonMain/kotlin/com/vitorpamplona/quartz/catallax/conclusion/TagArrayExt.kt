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

import com.vitorpamplona.quartz.catallax.conclusion.tags.CampaignFinalTag
import com.vitorpamplona.quartz.catallax.conclusion.tags.ContributionTag
import com.vitorpamplona.quartz.catallax.conclusion.tags.PaymentTag
import com.vitorpamplona.quartz.catallax.conclusion.tags.ResolutionTag
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip75ZapGoals.tags.AmountTag

fun TagArray.resolution() = fastFirstNotNullOfOrNull(ResolutionTag::parse)

fun TagArray.hasResolution() = fastAny(ResolutionTag::isResolution)

fun TagArray.concludedTask() = fastFirstNotNullOfOrNull { ATag.parseIfOfKind(it, TASK_KIND) }

fun TagArray.hasConcludedTask() = fastAny { ATag.isTaggedWithKind(it, TASK_KIND) }

fun TagArray.contribution() = fastFirstNotNullOfOrNull(ContributionTag::parse)

fun TagArray.payment() = fastFirstNotNullOfOrNull(PaymentTag::parse)

fun TagArray.paidInSats() = fastFirstNotNullOfOrNull(AmountTag::parse)

fun TagArray.isCampaignFinal() = fastFirstNotNullOfOrNull(CampaignFinalTag::parse) ?: false

private val TASK_KIND = CatallaxTaskEvent.KIND.toString()
