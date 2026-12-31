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

/** A weight or size as a non-negative decimal number, or null: units and prices never carry a sign or an exponent. */
internal fun parseMeasure(value: String): Double? =
    value
        .trim()
        .takeIf(DECIMAL::matches)
        ?.toDoubleOrNull()
        ?.takeIf { it.isFinite() }

internal val DECIMAL = Regex("[0-9]+(\\.[0-9]+)?")

/** Grams in one of [unit], for the metric and the pound units sellers write; null for another unit. */
internal fun gramsPer(unit: String?): Double? =
    when (unit?.trim()?.lowercase()) {
        "mg" -> 0.001
        "g" -> 1.0
        "kg" -> 1_000.0
        "t" -> 1_000_000.0
        "oz" -> 28.349523125
        "lb", "lbs" -> 453.59237
        else -> null
    }

/** Centimeters in one of [unit]; null for a unit that is not one of length Quartz knows. */
internal fun centimetersPer(unit: String?): Double? =
    when (unit?.trim()?.lowercase()) {
        "mm" -> 0.1
        "cm" -> 1.0
        "m" -> 100.0
        "in" -> 2.54
        "ft" -> 30.48
        else -> null
    }
