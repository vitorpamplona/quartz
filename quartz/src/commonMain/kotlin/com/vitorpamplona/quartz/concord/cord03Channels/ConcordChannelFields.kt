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
package com.vitorpamplona.quartz.concord.cord03Channels

import com.vitorpamplona.quartz.concord.cord04Roles.ConcordJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * How a client opens a Channel (CORD-03 §2 `view`): a presentation hint only, the same Chat Plane
 * whatever it says. [CHAT] opens the timeline, [FORUM] a feed of titled posts, [VOICE] its call with
 * the chat beside it. An unknown or absent value reads as [CHAT].
 */
enum class ConcordChannelView(
    val wire: String,
) {
    CHAT("chat"),
    FORUM("forum"),
    VOICE("voice"),
    ;

    companion object {
        /** The view [wire] names, or [CHAT] for anything else. */
        fun of(wire: String?): ConcordChannelView = entries.firstOrNull { it.wire == wire } ?: CHAT
    }
}

/**
 * Readers and writers of a Channel's `view` and `topic` (CORD-03 §2), protocol fields every editor
 * round-trips. They read from a plain edition's content or an opened seal's fields alike.
 */
object ConcordChannelFields {
    /** A `topic` past this many UTF-8 bytes reads as absent (CORD-03 §2). */
    const val TOPIC_MAX_BYTES = 1024

    private fun objectOf(content: String): JsonObject? =
        try {
            ConcordJson.instance.parseToJsonElement(content) as? JsonObject
        } catch (_: Exception) {
            null
        }

    /**
     * The Channel's [ConcordChannelView]: its `view` when a string, else the reserved `"voice": true`
     * of an older edition while `view` is absent, else [ConcordChannelView.CHAT].
     */
    fun viewOf(content: JsonObject): ConcordChannelView {
        val view = content["view"]
        if (view != null) return ConcordChannelView.of((view as? JsonPrimitive)?.takeIf { it.isString }?.content)
        val voice = (content["voice"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        return if (voice == true) ConcordChannelView.VOICE else ConcordChannelView.CHAT
    }

    /** [viewOf] a plain Channel edition's JSON [content]. */
    fun viewOf(content: String): ConcordChannelView = objectOf(content)?.let(::viewOf) ?: ConcordChannelView.CHAT

    /** The Channel's `topic`, or null when absent, not a string, empty or past [TOPIC_MAX_BYTES]. */
    fun topicOf(content: JsonObject): String? {
        val p = content["topic"] as? JsonPrimitive ?: return null
        if (!p.isString) return null
        return p.content.takeIf { isValidTopic(it) }
    }

    /** [topicOf] a plain Channel edition's JSON [content]. */
    fun topicOf(content: String): String? = objectOf(content)?.let(::topicOf)

    /** True when [topic] stands as a `topic`: non-empty and at most [TOPIC_MAX_BYTES] UTF-8 bytes. */
    fun isValidTopic(topic: String): Boolean = topic.isNotEmpty() && topic.encodeToByteArray().size <= TOPIC_MAX_BYTES

    /**
     * Lays [view] onto a Channel's [content] (a plain edition), every other field kept; null when the
     * content is no JSON object. [ConcordChannelView.CHAT] is written explicitly, so an older
     * `"voice": true` stops reading as voice (CORD-03 §2).
     */
    fun withView(
        content: String,
        view: ConcordChannelView,
    ): String? {
        val base = objectOf(content)?.toMutableMap() ?: return null
        base["view"] = JsonPrimitive(view.wire)
        return JsonObject(base).toString()
    }

    /**
     * Lays [topic] onto a Channel's [content] (a plain edition), removed when null or blank, every
     * other field kept; null when the content is no JSON object or [topic] is past [TOPIC_MAX_BYTES].
     */
    fun withTopic(
        content: String,
        topic: String?,
    ): String? {
        val base = objectOf(content)?.toMutableMap() ?: return null
        val t = topic?.trim()
        if (t.isNullOrEmpty()) {
            base.remove("topic")
        } else {
            if (!isValidTopic(t)) return null
            base["topic"] = JsonPrimitive(t)
        }
        return JsonObject(base).toString()
    }
}
