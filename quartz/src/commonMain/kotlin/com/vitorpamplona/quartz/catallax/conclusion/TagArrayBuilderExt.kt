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
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxContribution
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.conclusion.tags.ContributionTag
import com.vitorpamplona.quartz.catallax.conclusion.tags.PaymentTag
import com.vitorpamplona.quartz.catallax.conclusion.tags.ResolutionTag
import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.tags.ParticipantTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip75ZapGoals.tags.AmountTag

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.resolution(resolution: CatallaxResolution) = addUnique(ResolutionTag.assemble(resolution))

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.participant(
    user: PTag,
    role: CatallaxRole,
) = add(ParticipantTag.assemble(user.pubKey, user.relayHint, role))

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.eventRef(
    eventId: HexKey,
    relay: NormalizedRelayUrl? = null,
    marker: String? = null,
) = add(MarkedEventTag.assemble(eventId, relay, marker))

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.contribution(contribution: CatallaxContribution) = addUnique(ContributionTag.assemble(contribution))

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.payment(payment: String) = addUnique(PaymentTag.assemble(payment))

/** The amount paid, in sats (the tag is `amount`, as on the task). */
fun TagArrayBuilder<CatallaxTaskConclusionEvent>.paidInSats(sats: Long) = addUnique(AmountTag.assemble(sats))

fun TagArrayBuilder<CatallaxTaskConclusionEvent>.campaignFinal(final: Boolean) = addUnique(CampaignFinalTag.assemble(final))
