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

/** Where a package is. */
enum class ShippingStatus(
    val code: String,
) {
    PROCESSING("processing"),
    SHIPPED("shipped"),
    DELIVERED("delivered"),

    /** A delay, a failed attempt, a loss or something else that needs talking about. */
    EXCEPTION("exception"),
    ;

    companion object {
        /** Null for a status the spec does not define: never guess which one it means. */
        fun of(code: String?) = entries.firstOrNull { it.code == code }
    }
}

/** `["status", <processing|shipped|delivered|exception>]` on a shipping update. */
class ShippingStatusTag {
    companion object {
        const val TAG_NAME = "status"

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** The raw value, so a reader can tell an unknown status from an absent one. */
        fun parse(tag: Array<String>): String? = tag.valueOf(TAG_NAME)

        fun assemble(status: ShippingStatus) = arrayOf(TAG_NAME, status.code)
    }
}
