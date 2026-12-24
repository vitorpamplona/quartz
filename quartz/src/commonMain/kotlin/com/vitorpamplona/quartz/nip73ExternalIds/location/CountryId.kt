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
package com.vitorpamplona.quartz.nip73ExternalIds.location

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip73ExternalIds.ExternalId
import com.vitorpamplona.quartz.utils.ensure

/** An ISO 3166 country (`iso3166:VE`) or subdivision (`iso3166:US-CA`). */
@Stable
class CountryId(
    val code: String,
    val hint: String? = null,
) : ExternalId {
    override fun toScope() = toScope(code)

    override fun toKind() = KIND

    override fun hint() = hint

    /** The two-letter country: `US` for `US-CA`. */
    fun country() = code.substringBefore('-').uppercase()

    companion object {
        const val KIND = "iso3166"
        const val PREFIX_COLON = "iso3166:"

        fun toScope(code: String) = PREFIX_COLON + code.uppercase()

        fun parse(
            encoded: String,
            hint: String? = null,
        ): CountryId? {
            ensure(encoded.startsWith(PREFIX_COLON)) { return null }
            ensure(encoded.length > PREFIX_COLON.length) { return null }
            return CountryId(encoded.substring(PREFIX_COLON.length).uppercase(), hint)
        }
    }
}
