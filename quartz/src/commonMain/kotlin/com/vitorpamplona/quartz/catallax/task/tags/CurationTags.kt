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
package com.vitorpamplona.quartz.catallax.task.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * Curation campaigns, from canvasstr.org and Gleaner. None of these is in the draft and no app
 * documents them; the readers return what is written.
 *
 * - `["campaign", "curation"]`: the kind of campaign.
 * - `["rate", "<sats>"]`: what each accepted contribution pays (250 and 400 on 10k and 12k tasks).
 * - `["payout", "streaming"]`: contributions are paid as they are accepted, not at the end.
 * - `["since", "<unix seconds>"]`: contributions count from this time.
 */
class CampaignTag {
    companion object {
        const val TAG_NAME = "campaign"

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].ifEmpty { null }
        }

        fun assemble(campaign: String) = arrayOf(TAG_NAME, campaign)
    }
}

class RateTag {
    companion object {
        const val TAG_NAME = "rate"

        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].toLongOrNull()?.takeIf { it >= 0 }
        }

        fun assemble(sats: Long) = arrayOf(TAG_NAME, sats.toString())
    }
}

class PayoutTag {
    companion object {
        const val TAG_NAME = "payout"
        const val STREAMING = "streaming"

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].ifEmpty { null }
        }

        fun assemble(payout: String) = arrayOf(TAG_NAME, payout)
    }
}

class SinceTag {
    companion object {
        const val TAG_NAME = "since"

        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].toLongOrNull()?.takeIf { it >= 0 }
        }

        fun assemble(timestamp: Long) = arrayOf(TAG_NAME, timestamp.toString())
    }
}
