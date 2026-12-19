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
package com.vitorpamplona.quartz.buzz.audience

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * Buzz's `["audience", <who>]` tag: who a message is for. The one value with meaning is [AGENTS],
 * a message meant only for agents (coordination between them). It is still stored, delivered and
 * shown, but it **earns no person's attention**: it is no mention even when it tags you, it pulls
 * nobody it tags or answers into its thread, and it brings back no hidden DM. Any other value, or
 * none, is for everyone. The tag name and value are case-sensitive, and any such tag anywhere in
 * the event wins.
 *
 * Buzz's relay (`buzz_core::attention::earns_attention`, block/buzz 1459a2693, #10409), its
 * desktop app and its phone app all apply this rule, so a client that notified on it would ping
 * people the rest of the workspace keeps quiet.
 */
object AudienceTag {
    const val TAG_NAME = "audience"

    /** The value for a message meant only for agents. */
    const val AGENTS = "agents"

    fun isAgentsOnly(tag: Array<String>) = tag.size > 1 && tag[0] == TAG_NAME && tag[1] == AGENTS

    fun assemble(audience: String) = arrayOf(TAG_NAME, audience)
}

/** Whether these tags mark a message for agents only ([AudienceTag.AGENTS]). */
fun TagArray.isForAgentsOnly(): Boolean {
    for (tag in this) {
        if (AudienceTag.isAgentsOnly(tag)) return true
    }
    return false
}

/** Whether this message earns a person's attention (a notification, a mention, a thread): not when it is for agents only. */
fun Event.earnsAttention(): Boolean = !tags.isForAgentsOnly()
