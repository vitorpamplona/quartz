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
package com.vitorpamplona.quartz.nip01Core.relay.client.accessories

import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthBlockWatchTest {
    private val relay = RelayUrlNormalizer.normalize("wss://banning.relay/")
    private val other = RelayUrlNormalizer.normalize("wss://other.relay/")

    private fun auth(id: String) = AuthCmd(RelayAuthEvent(id, "b".repeat(64), 0, emptyArray(), "", "c".repeat(128)))

    private val authId = "a".repeat(64)
    private val banned = OkMessage(authId, false, "blocked: you are banned")

    @Test
    fun aRefusalAfterTheSendIsABlock() {
        val watch = AuthBlockWatch(setOf(relay))
        assertNull(watch.onAuthSent(relay, auth(authId)))
        assertTrue(watch.isBlocked(relay, banned))
    }

    @Test
    fun aRefusalBeforeTheSendIsReportedWithTheSend() {
        val watch = AuthBlockWatch(setOf(relay))
        assertFalse(watch.isBlocked(relay, banned))
        assertEquals(banned, watch.onAuthSent(relay, auth(authId)))
        // Reported once: the send consumed the held refusal.
        assertNull(watch.onAuthSent(relay, auth(authId)))
    }

    @Test
    fun onlyBlockedRefusalsCount() {
        val watch = AuthBlockWatch(setOf(relay))
        assertFalse(watch.isBlocked(relay, OkMessage(authId, false, "invalid: stale challenge")))
        assertNull(watch.onAuthSent(relay, auth(authId)))
        assertFalse(watch.isBlocked(relay, OkMessage(authId, false, "restricted: not a member")))
        assertFalse(watch.isBlocked(relay, OkMessage(authId, true, "")))
    }

    @Test
    fun aRefusalFromAnotherRelayDoesNotMatch() {
        val watch = AuthBlockWatch(setOf(relay, other))
        assertFalse(watch.isBlocked(other, banned))
        assertNull(watch.onAuthSent(relay, auth(authId)))
    }

    @Test
    fun unlistedRelaysAreIgnored() {
        val watch = AuthBlockWatch(setOf(relay))
        assertNull(watch.onAuthSent(other, auth(authId)))
        assertFalse(watch.isBlocked(other, banned))
    }
}
