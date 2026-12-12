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
package com.vitorpamplona.quartz.openfumes.points.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** Why the scorer gave points. Tags keep the code as written; this names the known ones. */
enum class AwardReason(
    val code: String,
) {
    /** A new price, or the first in 14 days: 10 points times how stale the last one was. */
    PRICE_CHANGE("price_change"),

    /** A second key saw the same price: 3 points. */
    CONFIRMATION("confirmation"),

    /** The first reporter's price was just confirmed: 5 points. */
    CONFIRMED_BONUS("confirmed_bonus"),

    /** The first person to give a nameless station its name: 15 points. */
    STATION_NAME("station_name"),

    /** The second person to give the same name: 3 points. */
    NAME_CONFIRMATION("name_confirmation"),
    ;

    companion object {
        fun parse(code: String): AwardReason? = entries.firstOrNull { it.code == code }
    }
}

/** `["reason", "price_change"]` */
class AwardReasonTag {
    companion object {
        const val TAG_NAME = "reason"

        fun isTag(tag: Array<String>) = tag.has(1) && tag[0] == TAG_NAME && tag[1].isNotEmpty()

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            return tag[1]
        }

        fun assemble(reason: String) = arrayOf(TAG_NAME, reason)

        fun assemble(reason: AwardReason) = assemble(reason.code)
    }
}
