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
package com.vitorpamplona.quartz.nip99Classifieds.shipping.tags

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip99Classifieds.tags.isCurrencyCode
import com.vitorpamplona.quartz.nip99Classifieds.tags.parseMeasure
import com.vitorpamplona.quartz.utils.ensure

/** What a shipping option charges by, on top of its base price. */
enum class UnitPriceBasis(
    val tagName: String,
) {
    WEIGHT("price-weight"),
    VOLUME("price-volume"),
    DISTANCE("price-distance"),
}

/**
 * `["price-weight", <price>, <currency>, <unit>]`, and the same for `price-volume` and
 * `price-distance`: [amount] for each [unit] of the package. Gamma's older `[<price>, <unit>]` is
 * read too, with the currency of the option's base price; [currency] is null when that has none, and
 * such a tag is written back in the older form.
 */
@Stable
data class UnitPriceTag(
    val basis: UnitPriceBasis,
    val amount: String,
    val currency: String?,
    val unit: String,
) {
    fun toTagArray(): Array<String> = if (currency == null) arrayOf(basis.tagName, amount, unit) else arrayOf(basis.tagName, amount, currency, unit)

    companion object {
        /** [baseCurrency] is the currency of the option's `price`, for the form that names none. */
        fun parse(
            tag: Array<String>,
            baseCurrency: String?,
        ): UnitPriceTag? {
            ensure(tag.has(2)) { return null }
            val basis = UnitPriceBasis.entries.firstOrNull { it.tagName == tag[0] } ?: return null
            ensure(parseMeasure(tag[1]) != null) { return null }
            val second = tag[2].trim()
            // A blank trailing slot is padding, not a unit.
            val third = tag.getOrNull(3)?.trim().orEmpty()
            val base = baseCurrency?.trim()?.ifEmpty { null }
            // One value is the unit, unless it is a currency: then the unit is what is missing.
            val unit = third.ifEmpty { second }
            ensure(unit.isNotEmpty() && !unit.equals(base, ignoreCase = true) && !isCurrencyCode(unit)) { return null }
            val currency = if (third.isEmpty()) base else second.ifEmpty { base }
            return UnitPriceTag(basis, tag[1].trim(), currency, unit)
        }
    }
}
