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
package com.vitorpamplona.quartz.catallax.arbiter.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** How an arbiter charges: a flat fee in sats, or a share of the task's payment. */
enum class CatallaxFeeType(
    val code: String,
) {
    FLAT("flat"),
    PERCENTAGE("percentage"),
    ;

    companion object {
        fun fromCode(code: String): CatallaxFeeType? = entries.firstOrNull { it.code == code }
    }
}

/** `["fee_type", "flat" | "percentage"]` */
class FeeTypeTag {
    companion object {
        const val TAG_NAME = "fee_type"

        fun parse(tag: Array<String>): CatallaxFeeType? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return CatallaxFeeType.fromCode(tag[1])
        }

        fun assemble(type: CatallaxFeeType) = arrayOf(TAG_NAME, type.code)
    }
}

/**
 * `["fee_amount", "<value>"]`: sats for a flat fee, a fraction from 0 to 1 for a percentage
 * (`0.05` is 5 %). Read as written; [CatallaxArbiterEvent] interprets it by the fee type.
 */
class FeeAmountTag {
    companion object {
        const val TAG_NAME = "fee_amount"

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].ifEmpty { null }
        }

        fun assemble(value: String) = arrayOf(TAG_NAME, value)
    }
}

/** `["min_amount", "<sats>"]`: the smallest task the arbiter takes. */
class MinAmountTag {
    companion object {
        const val TAG_NAME = "min_amount"

        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].toLongOrNull()?.takeIf { it >= 0 }
        }

        fun assemble(sats: Long) = arrayOf(TAG_NAME, sats.toString())
    }
}

/** `["max_amount", "<sats>"]`: the largest task the arbiter takes. */
class MaxAmountTag {
    companion object {
        const val TAG_NAME = "max_amount"

        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].toLongOrNull()?.takeIf { it >= 0 }
        }

        fun assemble(sats: Long) = arrayOf(TAG_NAME, sats.toString())
    }
}
