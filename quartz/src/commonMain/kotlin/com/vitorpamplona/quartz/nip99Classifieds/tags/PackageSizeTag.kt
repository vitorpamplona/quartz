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
package com.vitorpamplona.quartz.nip99Classifieds.tags

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.arrayOfNotNull
import com.vitorpamplona.quartz.utils.ensure

/**
 * Open Markets `["dim", <l>x<w>x<h>, <unit>]`: how big a product is, or a shipping option's limit.
 * Not NIP-94's `dim`, which is an image's pixels. Sellers also write two sides, for flat things.
 */
@Stable
data class PackageSizeTag(
    val dimensions: String,
    val unit: String?,
) {
    /** The two or three sides as written, in the tag's own unit. */
    fun sides(): List<Double> = parseSides(dimensions) ?: emptyList()

    /** [sides] in centimeters; null when the unit is absent or not one Quartz can convert. */
    fun sidesInCentimeters(): List<Double>? = centimetersPer(unit)?.let { per -> sides().map { it * per } }

    fun toTagArray() = assemble(dimensions, unit)

    companion object {
        const val TAG_NAME = "dim"

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** Null unless there are two or three sides, each a non-negative decimal number. */
        fun parse(
            tag: Array<String>,
            tagName: String = TAG_NAME,
        ): PackageSizeTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == tagName) { return null }
            ensure(parseSides(tag[1]) != null) { return null }
            return PackageSizeTag(tag[1].trim(), tag.getOrNull(2)?.trim()?.ifEmpty { null })
        }

        private fun parseSides(value: String): List<Double>? {
            val parts = value.trim().lowercase().split('x', limit = 5)
            if (parts.size !in 2..3) return null
            return parts.map { parseMeasure(it) ?: return null }
        }

        fun assemble(
            dimensions: String,
            unit: String?,
            tagName: String = TAG_NAME,
        ) = arrayOfNotNull(tagName, dimensions, unit)
    }
}
