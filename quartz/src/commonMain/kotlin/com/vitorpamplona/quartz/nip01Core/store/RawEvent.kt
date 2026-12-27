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
package com.vitorpamplona.quartz.nip01Core.store

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Kind
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.utils.EventFactory

/**
 * An event as it sits in storage: fields as plain strings, `tags` still in
 * its serialized-JSON form. This is the zero-decode currency of the relay
 * read path — a REQ that only needs to put the event back on the wire can
 * splice these strings straight into the outgoing frame via
 * [appendJsonObjectTo], skipping the tags parse, the [EventFactory]
 * dispatch to a kind-specific class, and the full re-serialization that
 * materializing an [Event] would cost per row.
 */
class RawEvent(
    val id: HexKey,
    val pubKey: HexKey,
    val createdAt: Long,
    val kind: Kind,
    val jsonTags: String,
    val content: String,
    val sig: HexKey,
) {
    fun <T : Event> toEvent() =
        EventFactory.create<T>(
            id,
            pubKey,
            createdAt,
            kind,
            OptimizedJsonMapper.fromJsonToTagArray(jsonTags),
            content,
            sig,
        )

    /**
     * An upper bound on what [appendJsonObjectTo] writes: presize a builder with
     * it and the append never grows the buffer, which would copy the whole
     * frame. [content]'s escapes are counted, not guessed: a kind 0's content
     * is itself JSON, about one char in six a quote.
     */
    internal fun jsonObjectLengthEstimate(): Int {
        var escapes = 0
        for (ch in content) {
            when {
                ch == '"' || ch == '\\' || ch == '\n' || ch == '\r' || ch == '\t' || ch == '\b' || ch == '\u000C' -> escapes += 1
                ch < ' ' -> escapes += 5
            }
        }
        return JSON_OBJECT_OVERHEAD + jsonTags.length + content.length + escapes
    }

    /**
     * Appends this event as a NIP-01 JSON object, reusing the stored
     * strings verbatim: `id`/`pubkey`/`sig` are validated hex, [jsonTags]
     * is already JSON; only [content] needs string escaping.
     */
    fun appendJsonObjectTo(builder: StringBuilder) {
        builder
            .append("{\"id\":\"")
            .append(id)
            .append("\",\"pubkey\":\"")
            .append(pubKey)
            .append("\",\"created_at\":")
            .append(createdAt)
            .append(",\"kind\":")
            .append(kind)
            .append(",\"tags\":")
            .append(jsonTags)
            .append(",\"content\":")
        appendJsonQuoted(builder, content)
        builder
            .append(",\"sig\":\"")
            .append(sig)
            .append("\"}")
    }

    companion object {
        /** The keys, punctuation, the three hex fields, a 19-digit `created_at` and a 10-digit `kind`. */
        private const val JSON_OBJECT_OVERHEAD = 7 + 64 + 12 + 64 + 15 + 19 + 8 + 10 + 8 + 11 + 2 + 8 + 128 + 2

        fun fromEvent(event: Event) =
            RawEvent(
                id = event.id,
                pubKey = event.pubKey,
                createdAt = event.createdAt,
                kind = event.kind,
                jsonTags = OptimizedJsonMapper.toJson(event.tags),
                content = event.content,
                sig = event.sig,
            )

        /**
         * Appends [value] as a JSON string literal, quotes included.
         * Minimal spec-compliant escaping (RFC 8259 §7): `"`, `\`, the
         * short control escapes, and `\u00xx` (lowercase, like Kite) for the rest of C0.
         * An unpaired surrogate, which UTF-8 cannot carry, is escaped the same way.
         * Everything else — including non-ASCII — passes through raw,
         * which is valid JSON and preserves the exact code points the
         * event id was hashed over.
         */
        fun appendJsonQuoted(
            builder: StringBuilder,
            value: String,
        ) {
            builder.append('"')
            for (i in value.indices) {
                val ch = value[i]
                when {
                    ch == '"' -> {
                        builder.append("\\\"")
                    }

                    ch == '\\' -> {
                        builder.append("\\\\")
                    }

                    ch == '\n' -> {
                        builder.append("\\n")
                    }

                    ch == '\r' -> {
                        builder.append("\\r")
                    }

                    ch == '\t' -> {
                        builder.append("\\t")
                    }

                    ch == '\b' -> {
                        builder.append("\\b")
                    }

                    ch == '\u000C' -> {
                        builder.append("\\f")
                    }

                    ch < ' ' || (ch.isSurrogate() && !isPaired(value, i)) -> {
                        builder.append("\\u")
                        val hex = ch.code.toString(16)
                        repeat(4 - hex.length) { builder.append('0') }
                        builder.append(hex)
                    }

                    else -> {
                        builder.append(ch)
                    }
                }
            }
            builder.append('"')
        }

        /** Whether the surrogate at [i] is half of a pair. */
        private fun isPaired(
            value: String,
            i: Int,
        ): Boolean =
            if (value[i].isHighSurrogate()) {
                i + 1 < value.length && value[i + 1].isLowSurrogate()
            } else {
                i > 0 && value[i - 1].isHighSurrogate()
            }
    }
}
