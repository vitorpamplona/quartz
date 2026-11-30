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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuthBlockTrackerTest {
    private val relay = RelayUrlNormalizer.normalize("wss://relay.example.com/")
    private val other = RelayUrlNormalizer.normalize("wss://other.example.com/")
    private val auth = AuthCmd(NostrSignerSync().sign(RelayAuthEvent.build(relay, "challenge")))
    private val banned = OkMessage(auth.event.id, false, "blocked: you are banned")

    @Test
    fun refusalOfAnAuthAlreadySentIsReportedAtOnce() {
        val tracker = AuthBlockTracker(setOf(relay))
        assertNull(tracker.onSent(relay, auth))
        val refusal = assertNotNull(tracker.onOk(relay, banned))
        assertEquals(relay, refusal.relay)
        assertEquals("blocked: you are banned", refusal.message)
    }

    /** The relay client writes the socket before `onSent` reaches the listeners. */
    @Test
    fun refusalThatArrivesBeforeOnSentIsReportedByOnSent() {
        val tracker = AuthBlockTracker(setOf(relay))
        assertNull(tracker.onOk(relay, banned))
        val refusal = assertNotNull(tracker.onSent(relay, auth))
        assertEquals("blocked: you are banned", refusal.message)
    }

    @Test
    fun onlyBlockedRefusalsOfOurAuthOnListedRelaysCount() {
        val tracker = AuthBlockTracker(setOf(relay))
        tracker.onSent(relay, auth)
        assertNull(tracker.onOk(relay, OkMessage(auth.event.id, false, "invalid: stale challenge")))
        assertNull(tracker.onOk(relay, OkMessage(auth.event.id, true, "")))
        assertNull(tracker.onOk(relay, OkMessage("ab".repeat(32), false, "blocked: another event")))
        assertNull(tracker.onOk(other, banned))
        assertNull(AuthBlockTracker(setOf(relay)).onSent(other, auth))
    }
}
