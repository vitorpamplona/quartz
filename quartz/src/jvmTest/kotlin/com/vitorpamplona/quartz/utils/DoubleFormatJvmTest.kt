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

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** [toJvmString] against the JVM's own `Double.toString()`, over every magnitude. */
class DoubleFormatJvmTest {
    @Test
    fun matchesDoubleToString() {
        val random = Random(42)
        repeat(1_000_000) {
            val value =
                when (it % 3) {
                    0 -> Double.fromBits(random.nextLong())
                    1 -> random.nextDouble(-1e9, 1e9)
                    else -> random.nextInt(-100_000, 100_000) / 100.0
                }
            assertEquals(value.toString(), value.toJvmString(), "for bits ${value.toRawBits()}")
        }
    }

    @Test
    fun matchesDoubleToStringOnSubnormals() {
        // So few bits that the JVM's two-digit rule picks other digits than the shortest's.
        for (bits in 1L..20_000L) {
            val value = Double.fromBits(bits)
            assertEquals(value.toString(), value.toJvmString(), "for bits $bits")
        }
        val random = Random(7)
        repeat(100_000) {
            val value = Double.fromBits(random.nextLong(1, 1L shl 52))
            assertEquals(value.toString(), value.toJvmString(), "for bits ${value.toRawBits()}")
        }
    }
}
