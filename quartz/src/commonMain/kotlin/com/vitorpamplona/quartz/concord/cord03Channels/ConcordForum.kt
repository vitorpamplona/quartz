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

import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent

/**
 * Titled posts (CORD-03 §3): a kind-9 message with a `["subject", <title>]` tag, its content the post
 * body and its threaded replies its comments. A forum view lists them as its feed; any Channel may
 * carry them, and a client without forum support shows them as ordinary messages.
 */
object ConcordForum {
    /** A writer keeps a `subject` within this many UTF-8 bytes; a reader cuts a longer one for display (CORD-03 §3). */
    const val SUBJECT_MAX_BYTES = 256

    /** True when [rumor] is a titled post: a kind-9 message carrying a non-empty `subject`. */
    fun isTitledPost(rumor: Event): Boolean = rumor.kind == ChatEvent.KIND && rumor.subject() != null

    /** [rumor]'s title for display, cut at a character boundary to [SUBJECT_MAX_BYTES], or null when it carries none. */
    fun titleOf(rumor: Event): String? {
        if (rumor.kind != ChatEvent.KIND) return null
        return rumor.subject()?.let { cut(it) }?.takeIf { it.isNotBlank() }
    }

    /** True when [title], trimmed, may be written: non-empty and at most [SUBJECT_MAX_BYTES] UTF-8 bytes. */
    fun isValidTitle(title: String): Boolean {
        val t = title.trim()
        return t.isNotEmpty() && t.encodeToByteArray().size <= SUBJECT_MAX_BYTES
    }

    /** [text] cut at a code point boundary to [SUBJECT_MAX_BYTES] UTF-8 bytes. */
    fun cut(text: String): String {
        if (text.encodeToByteArray().size <= SUBJECT_MAX_BYTES) return text
        val sb = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val chars = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            val piece = text.substring(i, i + chars)
            val size = piece.encodeToByteArray().size
            if (bytes + size > SUBJECT_MAX_BYTES) break
            sb.append(piece)
            bytes += size
            i += chars
        }
        return sb.toString()
    }

    /**
     * The unsigned titled post [title] / [body] by [authorPubKey] in [channelId] at [epoch]: a
     * [ChannelChat.message] carrying the `subject` tag. Throws when [title] fails [isValidTitle].
     */
    fun post(
        authorPubKey: HexKey,
        channelId: HexKey,
        epoch: Long,
        title: String,
        body: String,
        createdAt: Long,
        extraTags: Array<Array<String>> = emptyArray(),
        ms: Int = MsTag.remainderFor(createdAt),
    ): Event {
        require(isValidTitle(title)) { "a post title is 1..$SUBJECT_MAX_BYTES UTF-8 bytes" }
        val tags = arrayOf(SubjectTag.assemble(title.trim())) + extraTags.filterNot { it.isNotEmpty() && it[0] == SubjectTag.TAG_NAME }
        return ChannelChat.message(authorPubKey, channelId, epoch, body, createdAt, tags, ms)
    }
}
