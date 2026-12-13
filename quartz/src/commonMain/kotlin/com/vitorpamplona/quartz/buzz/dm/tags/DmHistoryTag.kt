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
package com.vitorpamplona.quartz.buzz.dm.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * What a Buzz DM add (`kind:41011`) does with the DM's history, `["history", <choice>]` (buzz
 * `97d5a46cc`, `handle_dm_add_member`): [INCLUDE] grows the DM in place and shows the newcomer its
 * earlier messages; [ASK] makes the relay refuse with `needs-choice: history` (BuzzDmRules.NEEDS_HISTORY_CHOICE)
 * so the client can ask the user first; no tag (what older clients send) adds no one in place: the
 * relay finds or creates the DM of the old people plus the newcomer. [AGENTS] (buzz `5e00da8bb`,
 * advertised as `buzz-dm-agents` in NIP-11) adds agents to this very DM with its history, or changes
 * nothing: the relay refuses the whole add with `invalid: only agents join this DM in place` when
 * anyone it names is a person.
 */
class DmHistoryTag {
    companion object {
        const val TAG_NAME = "history"

        const val INCLUDE = "include"
        const val ASK = "ask"
        const val AGENTS = "agents"

        fun parse(tag: Array<String>): String? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            return tag[1]
        }

        fun assemble(choice: String) = arrayOf(TAG_NAME, choice)
    }
}
