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
 * Buzz's **unlisted channels** (NOSTR.md "Unlisted channels", NIP-11 `buzz-unlisted-channels`): an
 * unlisted open channel works like a link-shared document. For a non-member it is left out of every
 * read that does not name it (channel lists, a 39000 REQ without `#d`, messages, COUNT, search), but
 * naming it by `#h` (or `#d` on 39000-39003) reads it and a 9021 joins it. Not an access control.
 *
 * - On a create (9007) or an edit (9002) it is `["unlisted", "true"|"false"]`, owners and admins only;
 *   a missing tag means "listed" on a create and "no change" on an edit.
 * - On the relay-signed 39000 it is a bare `["unlisted"]` flag while on.
 *
 * A relay without the extension ignores the tag and lists the channel, so a client checks
 * [NIP11_EXTENSION] before offering it.
 */
class BuzzUnlistedTag {
    companion object {
        const val TAG_NAME = "unlisted"

        /** The NIP-11 `supported_extensions` entry of relays that honour it. */
        const val NIP11_EXTENSION = "buzz-unlisted-channels"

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

        /** Whether [tag] is the 39000's flag: `unlisted` with no value (or an empty or `true` one). */
        fun isFlag(tag: Array<String>): Boolean = tag.isNotEmpty() && tag[0] == TAG_NAME && (tag.size == 1 || tag[1].isEmpty() || tag[1] == "true")

        fun assemble(on: Boolean) = arrayOf(TAG_NAME, on.toString())
    }
}
