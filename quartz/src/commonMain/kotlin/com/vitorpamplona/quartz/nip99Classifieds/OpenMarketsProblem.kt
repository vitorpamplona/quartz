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
package com.vitorpamplona.quartz.nip99Classifieds

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach

/**
 * One way an Open Markets event breaks the spec, as the `problems()` of the listing, review and
 * order classes report it. Tags are named by their tag name. A reader decides which ones matter to
 * it: a missing `subject` stops nothing, two `price` tags do. Kinds of problem may be added, so a
 * `when` over them needs an `else`.
 */
@Immutable
sealed interface OpenMarketsProblem {
    /** The tag these rules require is absent. */
    data class Missing(
        val tagName: String,
    ) : OpenMarketsProblem

    /** A tag the spec allows once appears again, so none of its values can be trusted. */
    data class Repeated(
        val tagName: String,
    ) : OpenMarketsProblem

    /** The tag is there but its value cannot be read as what the spec says it is. */
    data class Malformed(
        val tagName: String,
        val value: String?,
    ) : OpenMarketsProblem

    /** An order item sold by somebody other than the merchant the order is addressed to. */
    data class ItemFromAnotherMerchant(
        val item: Address,
    ) : OpenMarketsProblem

    /** `supersedes` names the listing that carries it. */
    data object SupersedesItself : OpenMarketsProblem

    /** A variation names no `variable` parent, or more than one. */
    data object WrongParentCount : OpenMarketsProblem

    /** A review whose `d` names one subject and whose `a` or `p` names another. */
    data object SubjectMismatch : OpenMarketsProblem
}

/** Counts and checks the tags of one event into a list of [OpenMarketsProblem]s, one tag name at a time. */
internal class ProblemCollector(
    private val tags: TagArray,
) {
    private val found = ArrayList<OpenMarketsProblem>()

    fun add(problem: OpenMarketsProblem) {
        found.add(problem)
    }

    fun exactlyOne(
        tagName: String,
        isValid: (Array<String>) -> Boolean,
    ) = check(tagName, required = true, repeatable = false, isValid)

    fun atMostOne(
        tagName: String,
        isValid: (Array<String>) -> Boolean,
    ) = check(tagName, required = false, repeatable = false, isValid)

    fun atLeastOne(
        tagName: String,
        isValid: (Array<String>) -> Boolean,
    ) = check(tagName, required = true, repeatable = true, isValid)

    fun each(
        tagName: String,
        isValid: (Array<String>) -> Boolean,
    ) = check(tagName, required = false, repeatable = true, isValid)

    private fun check(
        tagName: String,
        required: Boolean,
        repeatable: Boolean,
        isValid: (Array<String>) -> Boolean,
    ) {
        var count = 0
        tags.fastForEach { tag ->
            if (tag.isNotEmpty() && tag[0] == tagName) {
                count++
                if (!isValid(tag)) found.add(OpenMarketsProblem.Malformed(tagName, tag.getOrNull(1)))
            }
        }
        if (required && count == 0) found.add(OpenMarketsProblem.Missing(tagName))
        if (!repeatable && count > 1) found.add(OpenMarketsProblem.Repeated(tagName))
    }

    fun problems(): List<OpenMarketsProblem> = found
}

/** How many tags are named [tagName], well formed or not. */
internal fun TagArray.countNamed(tagName: String): Int {
    var count = 0
    fastForEach { if (it.isNotEmpty() && it[0] == tagName) count++ }
    return count
}

/** The value of the only tag named [tagName]; null when it is absent, malformed or repeated. */
internal inline fun <R : Any> TagArray.onlyOne(
    tagName: String,
    parse: (Array<String>) -> R?,
): R? {
    var result: R? = null
    var count = 0
    fastForEach { tag ->
        if (tag.isNotEmpty() && tag[0] == tagName) {
            count++
            result = parse(tag)
        }
    }
    return if (count == 1) result else null
}

/** A non-negative base-10 integer: digits only, so no sign, separator, exponent or space. */
internal fun String.toDigitsLongOrNull(): Long? = if (isNotEmpty() && all { it in '0'..'9' }) toLongOrNull() else null
