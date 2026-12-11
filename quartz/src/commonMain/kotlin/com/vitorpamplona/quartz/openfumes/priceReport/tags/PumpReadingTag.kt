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
package com.vitorpamplona.quartz.openfumes.priceReport.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.openfumes.UsdAmount
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["pump", "regular", "3.899"]`: what the pump showed for a fuel the reporter also has a receipt
 * for, whether or not it matches. The scorer warns of a pump that shows one price and charges
 * another.
 */
@Immutable
data class PumpReadingTag(
    val fuel: String,
    val mills: Long,
) {
    fun amount() = UsdAmount.format(mills)

    fun toTagArray() = assemble(fuel, mills)

    companion object {
        const val TAG_NAME = "pump"

        fun isTag(tag: Array<String>) = tag.has(2) && tag[0] == TAG_NAME

        fun parse(tag: Array<String>): PumpReadingTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            val mills = UsdAmount.parseMills(tag[2]) ?: return null
            return PumpReadingTag(tag[1], mills)
        }

        fun assemble(
            fuel: String,
            mills: Long,
        ) = arrayOf(TAG_NAME, fuel, UsdAmount.encode(mills))
    }
}
