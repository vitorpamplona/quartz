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
 * Buzz's **group handle** (NOSTR.md "Mentionable groups", buzz #10472): the name people type after `@`
 * to mention a group, 1 to [MAX_LENGTH] characters of lowercase `a-z`, `0-9` and `-`, unique among a
 * community's groups ignoring case.
 *
 * - On a group's create (9007) or edit (9002) it is `["handle", "<handle>"]`, owners and admins only;
 *   a missing tag means "no change" on an edit, and on a create the relay derives one from the name.
 *   The relay stores it lowercase without a leading `@` and refuses anything else that is not a valid
 *   handle, and a handle another group holds (`invalid: a group with handle "<handle>" already exists`).
 *   Only groups take it (`invalid: handle and mentionable are only available on groups`).
 * - On the relay-signed 39000 it is the same `["handle", "<handle>"]`.
 *
 * Ground truth: `group_handle_error` in `crates/buzz-sdk` and `mention_settings` in
 * `crates/buzz-relay/src/handlers/groups.rs`.
 */
class BuzzGroupHandleTag {
    companion object {
        const val TAG_NAME = "handle"

        const val MAX_LENGTH = 64

        /** The handle a 39000 (or a 9007/9002) carries, or null when the tag is absent or empty. */
        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return tag[1].ifEmpty { null }
        }

        /** Whether [handle] is a handle the relay stores as it is: lowercase, no `@`. */
        fun isValid(handle: String): Boolean = handle.length in 1..MAX_LENGTH && handle.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }

        /**
         * [input] as the relay stores it: a leading `@` dropped and lowercased, as Buzz's CLI accepts
         * it, or null when the result is still not a valid handle.
         */
        fun normalize(input: String): String? =
            input
                .trim()
                .removePrefix("@")
                .lowercase()
                .takeIf(::isValid)

        fun assemble(handle: String) = arrayOf(TAG_NAME, handle)
    }
}
