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
package com.vitorpamplona.quartz.catallax.conclusion.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.ensure

/** How a Catallax task ended. */
enum class CatallaxResolution(
    val code: String,
) {
    /** The work was accepted and the worker paid. */
    SUCCESSFUL("successful"),

    /** The arbiter rejected the work; the escrow goes back to the patron. */
    REJECTED("rejected"),

    /** The patron called the task off before it was done. */
    CANCELLED("cancelled"),

    /** The worker walked away from the task. */
    ABANDONED("abandoned"),
    ;

    companion object {
        fun fromCode(code: String): CatallaxResolution? = entries.firstOrNull { it.code == code }
    }
}

/** `["resolution", "successful" | "rejected" | "cancelled" | "abandoned"]` */
class ResolutionTag {
    companion object {
        const val TAG_NAME = "resolution"

        fun parse(tag: Array<String>): CatallaxResolution? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return CatallaxResolution.fromCode(tag[1])
        }

        fun isResolution(tag: Array<String>) = parse(tag) != null

        fun assemble(resolution: CatallaxResolution) = arrayOf(TAG_NAME, resolution.code)
    }
}

/** What a worker added for a curation campaign, such as a Brainstorm tag on an npub (kind 39999). */
@Immutable
data class CatallaxContribution(
    val address: Address,
    val relayHint: NormalizedRelayUrl?,
) {
    fun addressId() = address.toValue()
}

/** `["contribution", <kind:pubkey:d>, <relay>]`, from canvasstr.org and Gleaner (not in the draft). */
class ContributionTag {
    companion object {
        const val TAG_NAME = "contribution"

        fun parse(tag: Array<String>): CatallaxContribution? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            val address = AddressSerializer.parse(tag[1]) ?: return null
            val relay = if (tag.has(2)) RelayUrlNormalizer.normalizeHintOrNull(tag[2]) else null
            return CatallaxContribution(address, relay)
        }

        fun assemble(contribution: CatallaxContribution) = arrayOf(TAG_NAME, contribution.addressId(), contribution.relayHint?.url ?: "")
    }
}

/**
 * `["payment", <how>]`: how the worker was paid, from rfp.land, which writes `dry-run` for its
 * demos. Read as written.
 */
class PaymentTag {
    companion object {
        const val TAG_NAME = "payment"
        const val DRY_RUN = "dry-run"

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].ifEmpty { null }
        }

        fun assemble(payment: String) = arrayOf(TAG_NAME, payment)
    }
}

/**
 * `["campaign_final", "1"]`: canvasstr.org's mark that this conclusion closes a curation campaign
 * for good, rather than settling one of its contributions.
 */
class CampaignFinalTag {
    companion object {
        const val TAG_NAME = "campaign_final"

        fun parse(tag: Array<String>): Boolean? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return when (tag[1]) {
                "1", "true" -> true
                "0", "false" -> false
                else -> null
            }
        }

        fun assemble(final: Boolean) = arrayOf(TAG_NAME, if (final) "1" else "0")
    }
}
