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
package com.vitorpamplona.quartz.catallax.bid.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** What a worker asks to be paid, and in what unit (`sat` on rfp.land). */
@Immutable
data class CatallaxBidAmount(
    val amount: Long,
    val unit: String?,
) {
    /** The amount in sats, when the unit is sats (or not given). */
    fun inSats(): Long? = if (unit == null || unit in SAT_UNITS) amount else null

    companion object {
        const val SAT = "sat"
        private val SAT_UNITS = setOf("sat", "sats", "SAT", "SATS")
    }
}

/** `["bid", <amount>, <unit>]`, on a NIP-22 comment that bids on a Catallax task (rfp.land). */
class BidTag {
    companion object {
        const val TAG_NAME = "bid"

        fun parse(tag: Array<String>): CatallaxBidAmount? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            val amount = tag[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val unit = if (tag.has(2)) tag[2].ifEmpty { null } else null
            return CatallaxBidAmount(amount, unit)
        }

        fun assemble(amount: CatallaxBidAmount) = if (amount.unit != null) arrayOf(TAG_NAME, amount.amount.toString(), amount.unit) else arrayOf(TAG_NAME, amount.amount.toString())
    }
}

/** `["eta", <unix seconds>]`: when the worker says the work will be delivered. */
class EtaTag {
    companion object {
        const val TAG_NAME = "eta"

        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].toLongOrNull()?.takeIf { it > 0 }
        }

        fun assemble(eta: Long) = arrayOf(TAG_NAME, eta.toString())
    }
}
