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
package com.vitorpamplona.quartz.openfumes.claim

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.openfumes.claim.tags.ClaimEventTag
import com.vitorpamplona.quartz.openfumes.claim.tags.ClaimPartyTag

private fun TagArray.claimEvent(role: String) = fastFirstNotNullOfOrNull { ClaimEventTag.parse(it)?.takeIf { tag -> tag.role == role } }

private fun TagArray.claimParty(role: String) = fastFirstNotNullOfOrNull { ClaimPartyTag.parse(it)?.takeIf { tag -> tag.role == role } }

fun TagArray.claimedPledge() = claimEvent(ClaimEventTag.PLEDGE)

fun TagArray.claimedPledgeId() = fastFirstNotNullOfOrNull(ClaimEventTag::parsePledgeId)

fun TagArray.winningReport() = claimEvent(ClaimEventTag.REPORT)

fun TagArray.winningReportId() = fastFirstNotNullOfOrNull(ClaimEventTag::parseReportId)

fun TagArray.claimPledger() = claimParty(ClaimPartyTag.PLEDGER)

fun TagArray.claimPledgerKey() = fastFirstNotNullOfOrNull(ClaimPartyTag::parsePledgerKey)

fun TagArray.claimReporter() = claimParty(ClaimPartyTag.REPORTER)

fun TagArray.claimReporterKey() = fastFirstNotNullOfOrNull(ClaimPartyTag::parseReporterKey)
