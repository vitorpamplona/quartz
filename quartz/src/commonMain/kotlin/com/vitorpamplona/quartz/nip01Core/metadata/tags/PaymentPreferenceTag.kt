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
package com.vitorpamplona.quartz.nip01Core.metadata.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** How an Open Markets merchant wants to be paid. */
enum class PaymentPreference(
    val code: String,
) {
    /** Wait for the merchant's payment request. What an absent or unknown value means too. */
    MANUAL("manual"),

    /** Ecash may be sent with the order. */
    ECASH("ecash"),

    /** The merchant's Lightning address may be paid with the order. */
    LUD16("lud16"),
    ;

    companion object {
        fun of(code: String?) = code?.trim()?.lowercase()?.let { wanted -> entries.firstOrNull { it.code == wanted } }
    }
}

/** `["payment_preference", <manual|ecash|lud16>]` on a merchant's profile. */
class PaymentPreferenceTag {
    companion object {
        /** Also the field some clients write inside the profile's JSON instead of the tag. */
        const val TAG_NAME = "payment_preference"

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** The raw value: clients write some the spec does not have, such as `lightning`. */
        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotBlank()) { return null }
            return tag[1]
        }

        fun assemble(preference: PaymentPreference) = arrayOf(TAG_NAME, preference.code)
    }
}
