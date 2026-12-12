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
package com.vitorpamplona.quartz.nip5fSocketSigner

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.kite.KiteReader
import com.vitorpamplona.quartz.nip01Core.kite.KiteWriter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.nip5fPermissions
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.readNip5fPermissions
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.readNip5fTemplate
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.skipNip5fValue

/**
 * One JSON value of a NIP-5F message (a param, a result), kept as its text: the slice of the
 * line it came in, or the text a builder below wrote. Nothing is decoded until a method asks,
 * and then straight from the line, so a 1 MiB template is never copied into a tree or out of
 * its line first.
 */
class Nip5fValue internal constructor(
    private val source: String,
    private val start: Int,
    private val end: Int,
) {
    /** The value as JSON text. */
    val json: String get() = if (start == 0 && end == source.length) source else source.substring(start, end)

    /** The length of [json]. */
    val length: Int get() = end - start

    val isNull: Boolean get() = is4("null")

    /** A JSON string's text, or null for any other value. */
    fun stringOrNull(): String? = if (source[start] == '"') decode { readString() } else null

    /** A JSON boolean, or null for any other value. */
    fun booleanOrNull(): Boolean? =
        when {
            is4("true") -> true
            length == 5 && source.startsWith("false", start) -> false
            else -> null
        }

    /** NIP-55 permissions, `[{"type":…,"kind":…}]`, or null when it isn't that. */
    fun permissionsOrNull(): List<Nip5fPermission>? =
        if (source[start] != '[') {
            null
        } else {
            try {
                decode { readNip5fPermissions() }
            } catch (e: IllegalArgumentException) {
                null
            }
        }

    /**
     * A `sign_event` template, or why it isn't one: an object with exactly `kind`, `content`,
     * `tags` and `created_at`. A JSON string, or `pubkey`, `id` or `sig`, is invalid.
     */
    fun template(): Result<EventTemplate<Event>> =
        try {
            decode { readNip5fTemplate() }
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }

    /** A signed event, the `sign_event` result, or null when it isn't one. Not verified here. */
    fun eventOrNull(): Event? =
        if (source[start] != '{') {
            null
        } else {
            try {
                decode { readEventObject(1) }
            } catch (e: IllegalArgumentException) {
                null
            }
        }

    internal fun appendTo(sb: StringBuilder) {
        sb.append(source, start, end)
    }

    private fun is4(word: String) = length == 4 && source.startsWith(word, start)

    private fun <T> decode(read: KiteReader.() -> T): T = KiteReader.readRange(source, start, end, read)

    override fun equals(other: Any?): Boolean = other is Nip5fValue && length == other.length && source.regionMatches(start, other.source, other.start, length)

    override fun hashCode(): Int {
        var h = 0
        for (k in start until end) h = 31 * h + source[k].code
        return h
    }

    override fun toString(): String = json

    companion object {
        // Not NULL, TRUE and FALSE: those are C macros, and the Objective-C header of
        // QuartzKit would not compile with properties of those names.
        val JSON_NULL = Nip5fValue("null", 0, 4)
        val JSON_TRUE = Nip5fValue("true", 0, 4)
        val JSON_FALSE = Nip5fValue("false", 0, 5)

        fun string(value: String): Nip5fValue = whole(KiteWriter.write { string(value) })

        fun bool(value: Boolean): Nip5fValue = if (value) JSON_TRUE else JSON_FALSE

        /** The `sign_event` template: exactly `created_at`, `kind`, `tags` and `content`. */
        fun template(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): Nip5fValue = whole(KiteWriter.toJson(EventTemplate<Event>(createdAt, kind, tags, content)))

        fun permissions(permissions: List<Nip5fPermission>): Nip5fValue = whole(KiteWriter.write { nip5fPermissions(permissions) })

        fun event(event: Event): Nip5fValue = whole(event.toJson())

        /** [json] as it is, which must be one JSON value; throws [IllegalArgumentException] otherwise. */
        fun ofJson(json: String): Nip5fValue {
            val range = KiteReader.readRange(json, 0, json.length) { skipNip5fValue() }
            return Nip5fValue(json, (range ushr 32).toInt(), range.toInt())
        }

        private fun whole(json: String) = Nip5fValue(json, 0, json.length)
    }
}
