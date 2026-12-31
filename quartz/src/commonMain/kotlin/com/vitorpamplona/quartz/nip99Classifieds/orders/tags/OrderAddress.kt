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
package com.vitorpamplona.quartz.nip99Classifieds.orders.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach

/**
 * A delivery address in parts, one `address_*` tag each. [region] is a state, province or
 * whatever the country has, and [country] should be an ISO 3166-1 alpha-2 code. [other] holds the
 * `address_*` tags the spec does not define, by their name without the prefix: a country may need
 * its own.
 */
@Immutable
class OrderAddress(
    val name: String? = null,
    val line1: String? = null,
    val line2: String? = null,
    val city: String? = null,
    val region: String? = null,
    val postal: String? = null,
    val country: String? = null,
    val note: String? = null,
    val other: Map<String, String> = emptyMap(),
) {
    /** The parts in one line, for clients that read only the `address` tag. The [note] is left out. Null when empty. */
    fun toOneLine(): String? =
        listOf(name, line1, line2, city, listOf(region, postal).mapNotNull(::filled).joinToString(" "), country)
            .mapNotNull(::filled)
            .joinToString(", ")
            .ifEmpty { null }

    /** One tag per part that has something in it. */
    fun toTags(): List<Array<String>> =
        buildList {
            fun part(
                suffix: String,
                value: String?,
            ) {
                filled(value)?.let { add(arrayOf(TAG_PREFIX + suffix, it)) }
            }
            part(NAME, name)
            part(LINE1, line1)
            part(LINE2, line2)
            part(CITY, city)
            part(REGION, region)
            part(POSTAL, postal)
            part(COUNTRY, country)
            part(NOTE, note)
            other.forEach { (suffix, value) -> if (suffix !in KNOWN) part(suffix, value) }
        }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is OrderAddress &&
                    name == other.name &&
                    line1 == other.line1 &&
                    line2 == other.line2 &&
                    city == other.city &&
                    region == other.region &&
                    postal == other.postal &&
                    country == other.country &&
                    note == other.note &&
                    this.other == other.other
            )

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + line1.hashCode()
        result = 31 * result + line2.hashCode()
        result = 31 * result + city.hashCode()
        result = 31 * result + region.hashCode()
        result = 31 * result + postal.hashCode()
        result = 31 * result + country.hashCode()
        result = 31 * result + note.hashCode()
        result = 31 * result + other.hashCode()
        return result
    }

    /** Without the address: this is where somebody lives, and it has no place in a log. */
    override fun toString(): String = "OrderAddress(hidden)"

    companion object {
        const val TAG_PREFIX = "address_"

        private const val NAME = "name"
        private const val LINE1 = "line1"
        private const val LINE2 = "line2"
        private const val CITY = "city"
        private const val REGION = "region"
        private const val POSTAL = "postal"
        private const val COUNTRY = "country"
        private const val NOTE = "note"

        private val KNOWN = setOf(NAME, LINE1, LINE2, CITY, REGION, POSTAL, COUNTRY, NOTE)

        private fun filled(value: String?): String? = value?.trim()?.ifEmpty { null }

        /** The address an order's tags spell out, or null when they have no part of one. The first of a repeated part wins. */
        fun parse(tags: TagArray): OrderAddress? {
            var parts: LinkedHashMap<String, String>? = null
            tags.fastForEach { tag ->
                if (tag.size > 1 && tag[0].length > TAG_PREFIX.length && tag[0].startsWith(TAG_PREFIX)) {
                    val value = filled(tag[1]) ?: return@fastForEach
                    val map = parts ?: LinkedHashMap<String, String>().also { parts = it }
                    val suffix = tag[0].substring(TAG_PREFIX.length)
                    if (suffix !in map) map[suffix] = value
                }
            }
            val map = parts ?: return null
            return OrderAddress(
                name = map[NAME],
                line1 = map[LINE1],
                line2 = map[LINE2],
                city = map[CITY],
                region = map[REGION],
                postal = map[POSTAL],
                country = map[COUNTRY],
                note = map[NOTE],
                other = map.filterKeys { it !in KNOWN },
            )
        }
    }
}
