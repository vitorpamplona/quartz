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
package com.vitorpamplona.quartz.utils

import kotlin.test.Test
import kotlin.test.assertEquals

class DoubleFormatTest {
    @Test
    fun writesTheJvmNotationOnEveryPlatform() {
        val cases =
            listOf(
                2.0 to "2.0",
                -2.0 to "-2.0",
                0.0 to "0.0",
                -0.0 to "-0.0",
                0.5 to "0.5",
                1.25 to "1.25",
                100.0 to "100.0",
                1234567.0 to "1234567.0",
                9999999.5 to "9999999.5",
                1.0E7 to "1.0E7",
                12345678.9 to "1.23456789E7",
                0.001 to "0.001",
                0.00123 to "0.00123",
                1.0E-4 to "1.0E-4",
                -1.5E-7 to "-1.5E-7",
                1.0E21 to "1.0E21",
                1.0E300 to "1.0E300",
                Double.MIN_VALUE to "4.9E-324",
                Double.fromBits(2) to "9.9E-324",
                Double.fromBits(3) to "1.5E-323",
                Double.NaN to "NaN",
                Double.POSITIVE_INFINITY to "Infinity",
                Double.NEGATIVE_INFINITY to "-Infinity",
            )
        for ((value, expected) in cases) assertEquals(expected, value.toJvmString(), "for $value")
    }
}
