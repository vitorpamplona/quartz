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
package com.vitorpamplona.quartz.concord.cord04Roles.timeouts.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * The `["until", "<unix seconds>"]` tag of a Concord Timeout (CORD-04 §8): when the silence ends,
 * `0` lifting it. Decimal digits fitting a u64, leading zeros allowed; anything else is malformed.
 */
class UntilTag {
    companion object {
        const val TAG_NAME = "until"

        private val DIGITS = Regex("^[0-9]+$")

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME

        /**
         * The seconds in [tag], or null when it is not an `until` tag or not decimal digits fitting a
         * u64. A value past [Long.MAX_VALUE] but within a u64 reads as [Long.MAX_VALUE]: every reader
         * caps `until` at 28 days past the rumor anyway.
         */
        fun parse(tag: Array<String>): Long? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(DIGITS.matches(tag[1])) { return null }
            val value = tag[1].toULongOrNull() ?: return null
            return if (value > Long.MAX_VALUE.toULong()) Long.MAX_VALUE else value.toLong()
        }

        /** A negative [untilSecs] is written as `0` (a lift). */
        fun assemble(untilSecs: Long) = arrayOf(TAG_NAME, untilSecs.coerceAtLeast(0).toString())
    }
}
