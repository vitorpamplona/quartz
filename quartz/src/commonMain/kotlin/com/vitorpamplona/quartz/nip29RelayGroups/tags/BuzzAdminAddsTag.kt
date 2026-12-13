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
 * Buzz's **admin-only adds** setting (buzz `d87e13874`, NOSTR.md "Admin-only adds"): while it is on,
 * only a channel's owners and admins can add people (kind:9000) or change roles, and nobody joins on
 * their own (kind:9021 is refused with `restricted: only owners and admins can add people to this
 * channel`).
 *
 * - On a create (9007) or an edit (9002) it is `["admin_adds", "true"|"false"]`, sent by an owner or
 *   admin; a missing tag means "off" on a create and "no change" on an edit. Only stream, forum and
 *   group channels take it, and a group always has it on.
 * - On the relay-signed 39000 it is a bare `["admin_adds"]` flag while on, beside NIP-29 `restricted`
 *   and `closed`.
 *
 * Relays that know it advertise `buzz-admin-adds` in NIP-11; an older relay ignores the tag, so a
 * client checks for it before turning the setting on.
 */
class BuzzAdminAddsTag {
    companion object {
        const val TAG_NAME = "admin_adds"

        /** The NIP-11 `supported_extensions` entry of relays that enforce it. */
        const val NIP11_EXTENSION = "buzz-admin-adds"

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

        /** Whether [tag] is the 39000's flag: `admin_adds` with no value (or an empty one). */
        fun isFlag(tag: Array<String>): Boolean = tag.isNotEmpty() && tag[0] == TAG_NAME && (tag.size == 1 || tag[1].isEmpty() || tag[1] == "true")

        fun assemble(on: Boolean) = arrayOf(TAG_NAME, on.toString())
    }
}
