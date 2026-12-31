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
package com.vitorpamplona.quartz.nip01Core.relay.commands.toClient

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AsksForLoginTest {
    @Test
    fun aRefusalThatAsksForALoginIsReadWithOrWithoutThePrefix() {
        for (said in listOf(
            "auth-required: members only",
            "Auth-Required: members only",
            "auth-required",
            "restricted: auth required",
            "error: authentication is required to read",
            "this relay requires authentication",
            "needs NIP-42 auth",
            "please authenticate first",
            "you must be logged in",
            "blocked: you need to sign in",
        )) {
            assertTrue(MachineReadablePrefix.asksForLogin(said), said)
        }
    }

    @Test
    fun aRefusalForAnythingElseIsNot() {
        for (said in listOf(
            "",
            "restricted: not on the whitelist",
            "blocked: you are not authorized",
            "error: authors required",
            "invalid: author needed",
            "rate-limited: too many concurrent REQs",
            "blocked: wildcard subscriptions are not available",
            "restricted: sign up at relay.example",
        )) {
            assertFalse(MachineReadablePrefix.asksForLogin(said), said)
        }
    }
}
