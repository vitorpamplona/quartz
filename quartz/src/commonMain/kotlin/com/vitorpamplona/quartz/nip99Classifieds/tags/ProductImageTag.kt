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
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip99Classifieds.toDigitsLongOrNull

/**
 * An `image` tag as NIP-99 and Open Markets write it: `["image", <url>, <width>x<height>, <order>]`.
 * An unknown size keeps its place with an empty string. [order] sorts the gallery from low to high.
 */
@Stable
class ProductImageTag(
    val url: String,
    val dimensions: DimensionTag? = null,
    val order: Long? = null,
) {
    fun toTagArray() = assemble(url, dimensions, order)

    companion object {
        const val TAG_NAME = ImageTag.TAG_NAME

        fun isTag(tag: Array<String>) = parse(tag) != null

        fun parse(tag: Array<String>): ProductImageTag? {
            val url = ImageTag.parse(tag) ?: return null
            return ProductImageTag(url, tag.getOrNull(2)?.let { DimensionTag.parse(it) }, orderOf(tag))
        }

        /** The sort order; null when there is none or it is not a non-negative integer. */
        internal fun orderOf(tag: Array<String>): Long? = tag.getOrNull(3)?.toDigitsLongOrNull()

        /** False when the tag has a sort order that is not a non-negative integer. */
        fun hasValidOrder(tag: Array<String>): Boolean = tag.getOrNull(3).isNullOrEmpty() || orderOf(tag) != null

        fun assemble(
            url: String,
            dimensions: DimensionTag?,
            order: Long?,
        ): Array<String> =
            when {
                order != null -> arrayOf(TAG_NAME, url, dimensions?.toString() ?: "", order.toString())
                dimensions != null -> arrayOf(TAG_NAME, url, dimensions.toString())
                else -> arrayOf(TAG_NAME, url)
            }
    }
}
