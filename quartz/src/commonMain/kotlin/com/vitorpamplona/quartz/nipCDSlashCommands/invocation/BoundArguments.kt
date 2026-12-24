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
package com.vitorpamplona.quartz.nipCDSlashCommands.invocation

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType

/** One declared argument and what the invocation gave for it. */
@Immutable
data class BoundArgument(
    val arg: ArgTag,
    /** The text as written; empty when it was left out. */
    val raw: String,
    /** Null when it was left out or isn't of [ArgTag.type]. */
    val value: ArgValue?,
) {
    fun isMissing() = raw.isEmpty()

    /** Left out though required, or written as something its type can't read. */
    fun isInvalid() = value == null && (arg.required || raw.isNotEmpty())
}

/** An invocation's arguments read against one definition. */
@Immutable
data class BoundArguments(
    val arguments: List<BoundArgument>,
    /** What is left after the declared arguments, which the executor may still read. */
    val rest: String,
) {
    /** Whether every argument can be read. An invocation that fails is still ordinary text to send. */
    fun isValid() = arguments.none { it.isInvalid() }

    operator fun get(name: String): ArgValue? = arguments.firstOrNull { it.arg.name == name }?.value
}

/**
 * Reads this invocation's arguments as [args] declares them: separated by whitespace, by position,
 * and a [ArgType.TEXT] one takes the remainder verbatim, its newlines included.
 */
fun SlashCommandInvocation.bind(args: List<ArgTag>): BoundArguments {
    var position = 0
    val bound =
        args.map { arg ->
            val raw =
                if (arg.type == ArgType.TEXT) {
                    argumentText.substring(position).also { position = argumentText.length }
                } else {
                    while (position < argumentText.length && argumentText[position].isWhitespace()) position++
                    val start = position
                    while (position < argumentText.length && !argumentText[position].isWhitespace()) position++
                    argumentText.substring(start, position).also {
                        // The separator, so a text that follows starts where it was written.
                        if (position < argumentText.length) position++
                    }
                }
            BoundArgument(arg, raw, ArgValue.parse(arg, raw))
        }
    return BoundArguments(bound, argumentText.substring(position))
}
