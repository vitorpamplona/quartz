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
import com.vitorpamplona.quartz.nip70ProtectedEvts.isProtected

/**
 * NIP-70: "Reposts of protected events MUST NOT embed the reposted event. If a repost of a
 * protected event embeds the event anyway, relays SHOULD summarily reject it."
 *
 * The reposts are NIP-18's: kind 6 (of a kind 1 note) and kind 16 (of any other kind), whose
 * `content` is either empty or the reposted event's JSON. Their classes, `RepostEvent` and
 * `GenericRepostEvent`, are `nips`', which the relay doesn't depend on, so they are known here
 * by number, the same way on every relay whatever kind modules it installed.
 */
internal object ProtectedReposts {
    /** NIP-18's repost, `RepostEvent.KIND`. */
    const val REPOST = 6

    /** NIP-18's generic repost, `GenericRepostEvent.KIND`. */
    const val GENERIC_REPOST = 16

    /**
     * True when [event] is a repost whose content embeds an event tagged `["-"]`.
     *
     * The content is read as leniently as a NIP-59 rumor (every field optional), so a copy with
     * its signature or id stripped still counts: what NIP-70 keeps from spreading is the author's
     * event, not its proof. Content that is empty or not a JSON object embeds nothing, and is
     * left to the policy stack like any other repost.
     */
    fun embedsProtectedEvent(event: Event): Boolean {
        if (event.kind != REPOST && event.kind != GENERIC_REPOST) return false
        val content = event.content
        if (content.isBlank()) return false
        val embedded =
            try {
                OptimizedJsonMapper.fromJsonToRumor(content)
            } catch (_: Exception) {
                return false
            }
        return embedded.tags?.isProtected() == true
    }
}
