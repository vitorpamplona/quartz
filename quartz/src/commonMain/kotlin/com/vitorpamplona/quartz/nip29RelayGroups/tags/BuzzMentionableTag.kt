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
package com.vitorpamplona.quartz.nip29RelayGroups.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * Buzz's **mentionable** group setting (NOSTR.md "Mentionable groups", buzz #10472): while it is on,
 * anyone can mention the group with `@<handle>`, and a message names it with a
 * [com.vitorpamplona.quartz.buzz.groupMentions.BuzzGroupMentionTag]. Off by default.
 *
 * - On a group's create (9007) or edit (9002) it is `["mentionable", "true"|"false"]`, owners and
 *   admins only; a missing tag means "off" on a create and "no change" on an edit. The relay refuses
 *   turning it on while its operator has group mentions off (`BUZZ_MENTIONABLE_GROUPS`):
 *   `invalid: mentionable groups are turned off on this relay`.
 * - On the relay-signed 39000 of a mentionable, unarchived group it is a bare `["mentionable"]` flag,
 *   plus a `["t", "mentionable"]` after `P` so `{"kinds":[39000], "#t":["mentionable"]}` finds them
 *   all. A stream or forum may carry a `mentionable` label, so a channel is a mentionable group only
 *   when its type is `group` and it has the bare flag.
 *
 * Buzz's clients check [NIP11_EXTENSION] before they turn it on or mention a group.
 */
class BuzzMentionableTag {
    companion object {
        const val TAG_NAME = "mentionable"

        /** The `t` value that lists mentionable groups (`#t:["mentionable"]` on kind 39000). */
        const val DISCOVERY_LABEL = "mentionable"

        /** The NIP-11 `supported_extensions` entry of relays that notify a mentioned group. */
        const val NIP11_EXTENSION = "buzz-mentionable-groups"

        /** The value of a 9007/9002 tag: true/false, or null when it is not one of those. */
        fun parseValue(tag: Array<String>): Boolean? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return when (tag[1]) {
                "true" -> true
                "false" -> false
                else -> null
            }
        }

        /** Whether [tag] is the 39000's bare flag. */
        fun isFlag(tag: Array<String>): Boolean = tag.isNotEmpty() && tag[0] == TAG_NAME && (tag.size == 1 || tag[1].isEmpty() || tag[1] == "true")

        fun assemble(on: Boolean) = arrayOf(TAG_NAME, on.toString())
    }
}
