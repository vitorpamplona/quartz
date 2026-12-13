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
import com.vitorpamplona.quartz.openfumes.PriceSource
import com.vitorpamplona.quartz.utils.ensure

/**
 * Where a report's prices came from. `["evidence", "none"]` when every price was typed;
 * otherwise one tag per source with the fuels it is for, such as
 * `["evidence", "receipt", "regular"]` or `["evidence", "photo", "midgrade", "premium"]`. A fuel
 * has at most one source, and fuels in no tag were typed. Evidence is the reporter's word: the
 * photo never leaves their phone.
 */
@Immutable
data class PriceEvidenceTag(
    /** The source code as written (`PriceSource` names the known ones). */
    val source: String,
    val fuels: List<String> = emptyList(),
) {
    fun priceSource() = PriceSource.parse(source)

    fun toTagArray() = assemble(source, fuels)

    companion object {
        const val TAG_NAME = "evidence"

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME && tag[1].isNotEmpty()

        fun parse(tag: Array<String>): PriceEvidenceTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            if (tag.size <= 2) return PriceEvidenceTag(tag[1])
            val fuels = ArrayList<String>(tag.size - 2)
            for (i in 2 until tag.size) {
                if (tag[i].isNotEmpty()) fuels.add(tag[i])
            }
            return PriceEvidenceTag(tag[1], fuels)
        }

        /**
         * Whether this `evidence` tag names [fuel], without building the tag: the source as
         * written, or null when the tag is not evidence for [fuel].
         */
        fun parseSourceFor(
            tag: Array<String>,
            fuel: String,
        ): String? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            for (i in 2 until tag.size) {
                if (tag[i] == fuel) return tag[1]
            }
            return null
        }

        /**
         * `["evidence", source, fuels…]`. Throws [IllegalArgumentException] unless [source] is
         * `receipt`, `photo` or `sign` with at least one fuel, or `none` with none: OpenFumes
         * reads nothing else.
         */
        fun assemble(
            source: String,
            fuels: List<String>,
        ): Array<String> {
            if (source == PriceSource.NONE.code && fuels.isEmpty()) return assembleTyped()
            require(PriceSource.parseEvidence(source) != null) { "Not a price evidence source: $source" }
            require(fuels.isNotEmpty()) { "Evidence names the fuels it is for" }
            return arrayOf(TAG_NAME, source, *fuels.toTypedArray())
        }

        /** `["evidence", "none"]`: every price was typed. */
        fun assembleTyped() = arrayOf(TAG_NAME, PriceSource.NONE.code)
    }
}
