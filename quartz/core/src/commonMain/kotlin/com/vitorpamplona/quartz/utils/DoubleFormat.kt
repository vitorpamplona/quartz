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

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/**
 * This number as the JVM's `Double.toString()` writes it, on every platform: "2.0", "0.5",
 * "1.0E7", "1.0E-4". Tags carry numbers as text, and Kotlin/JS prints the same values as "2",
 * "0.5", "10000000", "0.0001", so an event built on the web would get different tags, and a
 * different id, than the same event built on the JVM or Native.
 *
 * The digits are the platform's own shortest round-trip digits; only the notation changes:
 * plain decimal with at least one fractional digit from 10^-3 up to 10^7, else `d.dddE<n>`.
 * Where the shortest is one digit, the JVM writes the closest two-digit decimal that reads back
 * as the same number: for normal numbers that is the digit and a 0, but a subnormal has so few
 * bits that it can differ ("4.9E-324", not "5.0E-324", for [Double.MIN_VALUE]).
 */
@InternalQuartzApi
fun Double.toJvmString(): String {
    if (isNaN()) return "NaN"
    if (isInfinite()) return if (this > 0) "Infinity" else "-Infinity"
    if (this == 0.0) return if (1.0 / this < 0) "-0.0" else "0.0"

    var s = toString()
    val negative = s[0] == '-'
    if (negative) s = s.substring(1)
    var exponent = 0
    val e = s.indexOfFirst { it == 'e' || it == 'E' }
    if (e >= 0) {
        exponent = s.substring(e + 1).removePrefix("+").toInt()
        s = s.substring(0, e)
    }
    val dot = s.indexOf('.')
    val integer = if (dot >= 0) s.substring(0, dot) else s
    var digits = integer + (if (dot >= 0) s.substring(dot + 1) else "")
    // The value is 0.<digits> times 10^point.
    var point = integer.length + exponent
    val leadingZeros = digits.indexOfFirst { it != '0' }
    digits = digits.substring(leadingZeros).trimEnd('0')
    point -= leadingZeros
    if (digits.length == 1 && abs(this) < MIN_NORMAL) {
        closestTwoDigits(abs(this), point - 1)?.let { (two, exponent) ->
            digits = two
            point = exponent + 1
        }
    }

    val out = StringBuilder(digits.length + 8)
    if (negative) out.append('-')
    val scientific = point - 1
    if (scientific in -3..6) {
        when {
            point <= 0 -> {
                out.append("0.")
                repeat(-point) { out.append('0') }
                out.append(digits)
            }

            point >= digits.length -> {
                out.append(digits)
                repeat(point - digits.length) { out.append('0') }
                out.append(".0")
            }

            else -> {
                out.append(digits, 0, point).append('.').append(digits, point, digits.length)
            }
        }
    } else {
        out.append(digits[0]).append('.')
        if (digits.length > 1) out.append(digits, 1, digits.length) else out.append('0')
        out.append('E').append(scientific)
    }
    return out.toString()
}

private const val MIN_NORMAL = 2.2250738585072014E-308

/**
 * The two-digit decimal d.d times 10^exponent closest to the subnormal [abs], whose shortest form
 * is one digit times 10^[exponent], or null if it doesn't read back as [abs]. The candidates span
 * that decade and the one below (9.9E-324 is closer to 2 * MIN_VALUE than 1.0E-323 is). Scaled in
 * two steps, as 10^-[exponent] overflows a Double.
 */
private fun closestTwoDigits(
    abs: Double,
    exponent: Int,
): Pair<String, Int>? {
    var mantissa = abs * 1e300 * 10.0.pow(-exponent - 300)
    var e = exponent
    if (mantissa < 1) {
        mantissa *= 10
        e--
    }
    var two = round(mantissa * 10).toInt()
    if (two >= 100) {
        two = 10
        e++
    }
    if ("${two / 10}.${two % 10}E$e".toDouble() != abs) return null
    return two.toString().trimEnd('0') to e
}
