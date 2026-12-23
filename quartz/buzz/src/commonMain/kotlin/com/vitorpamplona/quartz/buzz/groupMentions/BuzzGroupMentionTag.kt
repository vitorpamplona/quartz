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
package com.vitorpamplona.quartz.buzz.groupMentions

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * A Buzz **group mention** (NOSTR.md "Mentionable groups", buzz #10470): a stream message, forum post
 * or forum comment that mentions a mentionable group carries one `["g", "<group id>"]` per group and
 * writes the mention as `@<handle>` in its text; the relay notifies the group's current members. Buzz's
 * clients send it only to a relay that advertises
 * [com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag.NIP11_EXTENSION].
 *
 * NIP-52's geohash tag is `g` too; [parse] takes only a Buzz channel id (a UUID), which no geohash is.
 *
 * Ground truth: `group_mention_tag` in `crates/buzz-sdk/src/builders.rs` and
 * `crates/buzz-cli/src/commands/messages/group_mentions.rs`.
 */
class BuzzGroupMentionTag {
    companion object {
        const val TAG_NAME = "g"

        private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

        /** The group id a `g` tag names, or null when it is not a Buzz group mention (a geohash, say). */
        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(UUID.matches(tag[1])) { return null }
            return tag[1]
        }

        fun assemble(groupId: String): Array<String> {
            require(UUID.matches(groupId)) { "a group mention names a Buzz group id (a UUID), not '$groupId'" }
            return arrayOf(TAG_NAME, groupId)
        }

        /** Every group [tags] mention, in order, without repeats. */
        fun groupIds(tags: TagArray): List<String> {
            val result = mutableListOf<String>()
            tags.fastForEach { tag -> parse(tag)?.let { if (it !in result) result.add(it) } }
            return result
        }

        private fun isHandleChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-'

        /**
         * Whether [content] writes `@handle` as a mention: in any case, at the start or after a
         * character that is not a word character, and not continued by more of a handle. Unlike Buzz's
         * CLI this does not look inside Markdown code spans.
         */
        fun mentions(
            content: String,
            handle: String,
        ): Boolean {
            var from = 0
            while (true) {
                val at = content.indexOf("@$handle", from, ignoreCase = true)
                if (at < 0) return false
                val before = if (at == 0) null else content[at - 1]
                val afterIndex = at + 1 + handle.length
                val after = content.getOrNull(afterIndex)
                val startsMention = before == null || !(before.isLetterOrDigit() || before == '_')
                if (startsMention && (after == null || !isHandleChar(after))) return true
                from = at + 1
            }
        }

        /** [content] with `@handle` added at the end for each of [handles] it does not mention yet. */
        fun withHandles(
            content: String,
            handles: List<String>,
        ): String {
            val missing = handles.distinct().filterNot { mentions(content, it) }
            if (missing.isEmpty()) return content
            val added = missing.joinToString(" ") { "@$it" }
            return when {
                content.isEmpty() -> added
                content.last().isWhitespace() -> content + added
                else -> "$content $added"
            }
        }
    }
}
