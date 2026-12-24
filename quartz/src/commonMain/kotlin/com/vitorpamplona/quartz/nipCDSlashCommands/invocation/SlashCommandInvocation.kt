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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNpub

/**
 * A NIP-CD invocation, read from the start of an event's content:
 *
 * ```
 * /<command>[@nostr:<npub>] [<arg>...] [<text>]
 * ```
 *
 * It carries no tags, and what it means depends on the definition that answers it: [bind] reads
 * the arguments a definition declares.
 */
@Immutable
data class SlashCommandInvocation(
    /** The trigger, without its slash. */
    val command: String,
    /** The only executor it is for, or null when every matching definition answers. */
    val executor: HexKey? = null,
    /** Everything after the trigger and its one separating whitespace, verbatim. */
    val argumentText: String = "",
    /** How much of the content the trigger takes: `/ban@nostr:npub1…`. */
    val triggerLength: Int = command.length + 1,
) {
    /** The text to send. [executor] is written only when it targets one, as the spec asks. */
    fun toContent() = trigger(command, executor) + if (argumentText.isEmpty()) "" else " $argumentText"

    companion object {
        private const val BECH32_CHARS = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        private const val NOSTR_URI = "nostr:"
        private const val NPUB = "npub1"

        fun trigger(
            command: String,
            executor: HexKey? = null,
        ) = if (executor == null) "/$command" else "/$command@$NOSTR_URI${executor.hexToByteArray().toNpub()}"

        /** Null when [content] doesn't begin, at index 0, with an invocation: it is ordinary text. */
        fun parse(content: String): SlashCommandInvocation? {
            if (content.length < 2 || content[0] != '/') return null

            var end = 1
            while (end < content.length && !content[end].isWhitespace() && content[end] != '@') {
                // A path (`/etc/hosts`) is not a command.
                if (content[end] == '/') return null
                end++
            }
            if (end == 1) return null
            val command = content.substring(1, end)

            var executor: HexKey? = null
            if (end < content.length && content[end] == '@') {
                var start = end + 1
                if (content.startsWith(NOSTR_URI, start, ignoreCase = true)) start += NOSTR_URI.length
                if (!content.startsWith(NPUB, start)) return null
                // The key ends where the bech32 character set does.
                end = start + NPUB.length
                while (end < content.length && content[end] in BECH32_CHARS) end++
                val npub = Nip19Parser.uriToRoute(content.substring(start, end))?.entity as? NPub ?: return null
                executor = npub.hex
            }

            // One whitespace separates the trigger from what follows; any other belongs to it.
            val rest = if (end < content.length && content[end].isWhitespace()) end + 1 else end
            return SlashCommandInvocation(command, executor, content.substring(rest), end)
        }
    }
}
