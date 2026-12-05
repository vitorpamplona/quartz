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
package com.vitorpamplona.quartz.nip01Core.relay.client.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [RelayAuthStatus]'s rounds on their own, as a caller that drives them without [RelayAuthenticator] sees them. */
class RelayAuthStatusRoundsTest {
    /** A caller that never reports a decline keeps the rule it had: a repeated challenge is answered by the round signing it. */
    @Test
    fun aRepeatedChallengeIsDroppedUnlessTheRoundDeclined() {
        val status = RelayAuthStatus()
        assertTrue(status.beginRound("chal-1", interactive = true))
        assertFalse(status.beginRound("chal-1", interactive = true), "queued behind the round")
        assertNull(status.endRound(), "answered by the round that signed it")
    }

    @Test
    fun aRoundThatDeclinedSignsTheRepeatWithoutAPrompt() {
        val status = RelayAuthStatus()
        assertTrue(status.beginRound("chal-1", interactive = true))
        assertFalse(status.beginRound("chal-1", interactive = true))
        status.declinedRound()
        assertEquals("chal-1" to false, status.endRound(), "re-checked, never prompted twice")
        assertNull(status.endRound())
    }

    @Test
    fun aDeclinedNonInteractiveRoundMayStillPromptForTheRepeat() {
        val status = RelayAuthStatus()
        assertTrue(status.beginRound("chal-1", interactive = false))
        assertFalse(status.beginRound("chal-1", interactive = true))
        status.declinedRound()
        assertEquals("chal-1" to true, status.endRound(), "the relay's own challenge may prompt, as before")
    }

    /**
     * Between [RelayAuthStatus.endRound] closing a round and the signing coroutine's
     * [RelayAuthStatus.signingFinished], no round is open, so a request for the stored challenge would
     * start a second pass on what that round just answered.
     */
    @Test
    fun aRoundStillClosingAnswersItsChallengeUntilItFinishes() {
        val status = RelayAuthStatus()
        assertTrue(status.beginRound("chal-1", interactive = true))
        status.signingStarted()
        assertNull(status.endRound())
        assertTrue(status.answeredByClosingRound("chal-1"), "the round that answered it is still closing")
        assertFalse(status.answeredByClosingRound("chal-2"), "another challenge is not answered")
        status.signingFinished()
        assertFalse(status.answeredByClosingRound("chal-1"), "once it finished, a new identity may answer it")
    }

    @Test
    fun aDeclinedRoundStillClosingAnswersNothing() {
        val status = RelayAuthStatus()
        assertTrue(status.beginRound("chal-1", interactive = true))
        status.signingStarted()
        status.declinedRound()
        assertNull(status.endRound())
        assertFalse(status.answeredByClosingRound("chal-1"), "a decline answers nothing")
        status.signingFinished()
    }
}
