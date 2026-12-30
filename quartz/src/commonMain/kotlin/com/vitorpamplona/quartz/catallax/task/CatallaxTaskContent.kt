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
package com.vitorpamplona.quartz.catallax.task

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The content of a Catallax task proposal:
 * `{"title": "...", "description": "...", "requirements": "...", "deadline": <unix seconds>}`.
 *
 * Read leniently. Content that is not a JSON object, a field of the wrong type and a blank field
 * all read as null; nothing here throws.
 */
@Immutable
data class CatallaxTaskContent(
    val title: String?,
    val description: String?,
    val requirements: String?,
    val deadline: Long?,
) {
    companion object {
        const val TITLE = "title"
        const val DESCRIPTION = "description"
        const val REQUIREMENTS = "requirements"
        const val DEADLINE = "deadline"

        val EMPTY = CatallaxTaskContent(null, null, null, null)

        fun parse(content: String): CatallaxTaskContent {
            val json = jsonObjectOrNull(content) ?: return EMPTY
            return CatallaxTaskContent(
                title = json.stringOrNull(TITLE),
                description = json.stringOrNull(DESCRIPTION),
                requirements = json.stringOrNull(REQUIREMENTS),
                deadline = (json[DEADLINE] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull,
            )
        }

        /** The content the draft NIP describes; an absent field is left out. */
        fun assemble(
            title: String,
            description: String?,
            requirements: String?,
            deadline: Long?,
        ): String =
            buildJsonObject {
                put(TITLE, title)
                description?.let { put(DESCRIPTION, it) }
                requirements?.let { put(REQUIREMENTS, it) }
                deadline?.let { put(DEADLINE, it) }
            }.toString()

        /**
         * The content of a task's next version: [content] with only the fields that differ from
         * [parsed] rewritten, so another app's keys (and a deadline it wrote as a string) stay.
         * Content that is not a JSON object stays as it is when nothing changes; otherwise it
         * becomes the [description] unless one is given, under [title] or [fallbackTitle].
         */
        fun update(
            content: String,
            parsed: CatallaxTaskContent,
            title: String?,
            description: String?,
            requirements: String?,
            deadline: Long?,
            fallbackTitle: String,
        ): String {
            val changed = title != parsed.title || description != parsed.description || requirements != parsed.requirements || deadline != parsed.deadline
            val json = jsonObjectOrNull(content)
            if (json == null) {
                if (!changed) return content
                val text = content.trim().ifEmpty { null }
                return assemble(title ?: fallbackTitle, description ?: text, requirements, deadline)
            }
            if (!changed) return content
            val fields = LinkedHashMap<String, JsonElement>(json)

            fun set(
                key: String,
                old: Any?,
                new: Any?,
                value: JsonElement?,
            ) {
                if (old == new) return
                if (value == null) fields.remove(key) else fields[key] = value
            }
            set(TITLE, parsed.title, title, JsonPrimitive(title ?: fallbackTitle))
            set(DESCRIPTION, parsed.description, description, description?.let(::JsonPrimitive))
            set(REQUIREMENTS, parsed.requirements, requirements, requirements?.let(::JsonPrimitive))
            set(DEADLINE, parsed.deadline, deadline, deadline?.let(::JsonPrimitive))
            return JsonObject(fields).toString()
        }

        private fun jsonObjectOrNull(content: String): JsonObject? {
            val trimmed = content.trim()
            if (!trimmed.startsWith('{') || !trimmed.endsWith('}')) return null
            return try {
                Json.parseToJsonElement(trimmed) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun JsonObject.stringOrNull(key: String) =
            (this[key] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.ifEmpty { null }
    }
}
