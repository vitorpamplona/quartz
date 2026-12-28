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
 * How a Catallax task is paid for. Not in the draft NIP: grantless.org, canvasstr.org and Gleaner
 * write `single` (one patron) or `crowdfunding` (a NIP-75 zap goal, linked with `goal`).
 */
enum class CatallaxFundingType(
    val code: String,
) {
    SINGLE("single"),
    CROWDFUNDING("crowdfunding"),
    ;

    companion object {
        fun fromCode(code: String): CatallaxFundingType? = entries.firstOrNull { it.code == code }
    }
}

/** `["funding_type", "<single|crowdfunding>"]` */
class FundingTypeTag {
    companion object {
        const val TAG_NAME = "funding_type"

        fun parse(tag: Array<String>): CatallaxFundingType? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return CatallaxFundingType.fromCode(tag[1])
        }

        fun assemble(type: CatallaxFundingType) = arrayOf(TAG_NAME, type.code)
    }
}
