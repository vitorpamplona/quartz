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

/** Open Markets `["weight", <value>, <unit>]`: what a product weighs, or a shipping option's limit. */
@Stable
data class WeightTag(
    val value: String,
    val unit: String?,
) {
    /** The weight in grams; null when the unit is absent or not one Quartz can convert. */
    fun inGrams(): Double? = gramsPer(unit)?.let { per -> parseMeasure(value)?.let { it * per } }

    fun toTagArray() = assemble(value, unit)

    companion object {
        const val TAG_NAME = "weight"

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** Null when the value is not a non-negative decimal number. [tagName] is for the limits that share this shape. */
        fun parse(
            tag: Array<String>,
            tagName: String = TAG_NAME,
        ): WeightTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == tagName) { return null }
            ensure(parseMeasure(tag[1]) != null) { return null }
            return WeightTag(tag[1].trim(), tag.getOrNull(2)?.trim()?.ifEmpty { null })
        }

        fun assemble(
            value: String,
            unit: String?,
            tagName: String = TAG_NAME,
        ) = arrayOfNotNull(tagName, value, unit)
    }
}
