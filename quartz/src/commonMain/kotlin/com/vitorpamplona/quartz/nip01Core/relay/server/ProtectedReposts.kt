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
package com.vitorpamplona.quartz.nip01Core.relay.server

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip70ProtectedEvts.isProtected

/**
 * NIP-70: "Reposts of protected events MUST NOT embed the reposted event. If a repost of a
 * protected event embeds the event anyway, relays SHOULD summarily reject it."
 *
 * The reposts are NIP-18's: kind 6 (of a kind 1 note) and kind 16 (of any other kind), whose
 * `content` is either empty or the reposted event's JSON. They are matched by kind, not by class,
 * so the check holds for a repost the relay received as a plain [Event].
 */
internal object ProtectedReposts {
    /**
     * True when [event] is a repost whose content embeds an event tagged `["-"]`.
     *
     * The content is read as leniently as a NIP-59 rumor (every field optional), so a copy with
     * its signature or id stripped still counts: what NIP-70 keeps from spreading is the author's
     * event, not its proof. An object that holds a `["-"` but doesn't parse as an event (a `null`
     * tag, a quoted kind, junk after it) counts too: a lenient client may still show it, and
     * otherwise breaking the copy would get it past the check. Content that is empty, isn't an
     * object, or holds no `["-"` embeds nothing, and is left to the policy stack like any other
     * repost; the last is decided by a scan, so most reposts are never parsed.
     */
    fun embedsProtectedEvent(event: Event): Boolean {
        if (event.kind != RepostEvent.KIND && event.kind != GenericRepostEvent.KIND) return false
        val content = event.content
        if (!mayHoldProtectedTag(content)) return false
        val embedded =
            try {
                OptimizedJsonMapper.fromJsonToRumor(content)
            } catch (_: Exception) {
                return content.trimStart(' ', '\t', '\n', '\r').startsWith('{')
            }
        return embedded.tags?.isProtected() == true
    }

    /**
     * Whether [json] holds an array whose first element is the string `-`, as `"-"` or with its
     * `\u002d` escape, the only spellings JSON has for it. Every protected tag the parser can read
     * matches, so a content without one can't embed a protected event.
     */
    internal fun mayHoldProtectedTag(json: String): Boolean {
        var open = json.indexOf('[')
        while (open >= 0) {
            var i = open + 1
            while (i < json.length && json[i].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) i++
            if (i < json.length && json[i] == '"') {
                if (json.startsWith("-\"", i + 1) || json.regionMatches(i + 1, "\\u002d\"", 0, 7, ignoreCase = true)) return true
            }
            open = json.indexOf('[', open + 1)
        }
        return false
    }
}
