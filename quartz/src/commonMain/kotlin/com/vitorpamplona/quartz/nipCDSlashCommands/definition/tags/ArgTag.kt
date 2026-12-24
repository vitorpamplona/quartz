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
package com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** The types an argument can have, by the name the `arg` tag gives them. */
enum class ArgType(
    val code: String,
) {
    PUBKEY("pubkey"),
    EVENT("event"),
    ADDRESS("address"),
    RELAY("relay"),
    NUMBER("number"),
    BOOL("bool"),
    ENUM("enum"),
    WORD("word"),
    TEXT("text"),
    ;

    companion object {
        fun fromCode(code: String) = entries.firstOrNull { it.code == code }
    }
}

/**
 * `["arg", <name>, <type>, "required" | "optional", <label>, <choice>...]`: one argument, in order.
 * [choices] apply to [ArgType.ENUM] only.
 */
@Immutable
data class ArgTag(
    val name: String,
    val type: ArgType,
    val required: Boolean,
    val label: String? = null,
    val choices: List<String> = emptyList(),
) {
    fun toTagArray() = assemble(this)

    companion object {
        const val TAG_NAME = "arg"
        const val REQUIRED = "required"
        const val OPTIONAL = "optional"

        /** An argument of a type this version doesn't know is read as [ArgType.WORD]: one run of characters. */
        fun parse(tag: Array<String>): ArgTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            return ArgTag(
                name = tag[1],
                type = ArgType.fromCode(tag[2]) ?: ArgType.WORD,
                required = tag.getOrNull(3) != OPTIONAL,
                label = tag.getOrNull(4)?.ifEmpty { null },
                choices = if (tag.size > 5 && tag[2] == ArgType.ENUM.code) tag.drop(5).filter { it.isNotEmpty() } else emptyList(),
            )
        }

        fun assemble(arg: ArgTag): Array<String> {
            val base = listOf(TAG_NAME, arg.name, arg.type.code, if (arg.required) REQUIRED else OPTIONAL)
            // The label holds the place before the choices, so it is written, empty, when they follow.
            val label = arg.label ?: if (arg.choices.isEmpty()) null else ""
            return (base + listOfNotNull(label) + arg.choices).toTypedArray()
        }
    }
}
