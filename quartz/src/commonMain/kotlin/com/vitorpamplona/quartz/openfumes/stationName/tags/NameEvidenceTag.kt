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
package com.vitorpamplona.quartz.openfumes.stationName.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * How a driver knows a station's name: `["evidence", "sign"]` (they saw it there),
 * `["evidence", "receipt"]` (it is printed on their receipt) or `["evidence", "link", "https://…"]`
 * (a page that shows it). Anyone can give any link: show which site it goes to, and never open it
 * on the reader's behalf.
 */
@Immutable
data class NameEvidenceTag(
    val source: String,
    /** The page, for [LINK] evidence: an `https` address, else null. */
    val url: String? = null,
) {
    fun isLink() = source == LINK && url != null

    fun toTagArray() = assemble(source, url)

    companion object {
        const val TAG_NAME = "evidence"
        const val SIGN = "sign"
        const val RECEIPT = "receipt"
        const val LINK = "link"

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME && tag[1].isNotEmpty()

        fun parse(tag: Array<String>): NameEvidenceTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            if (tag[1] == LINK) {
                ensure(tag.has(2) && tag[2].startsWith("https://")) { return null }
                return NameEvidenceTag(LINK, tag[2])
            }
            return NameEvidenceTag(tag[1])
        }

        fun assemble(
            source: String,
            url: String? = null,
        ) = if (url != null) arrayOf(TAG_NAME, source, url) else arrayOf(TAG_NAME, source)

        fun assembleSign() = assemble(SIGN)

        fun assembleReceipt() = assemble(RECEIPT)

        fun assembleLink(url: String) = assemble(LINK, url)
    }
}
