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

import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.testing.FakeRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pool may replace a relay's client, and the old one's end can be reported after the new one connects. */
class RelayAuthenticatorReplacedClientTest {
    private class CapturingClient : INostrClient by EmptyNostrClient() {
        lateinit var captured: RelayConnectionListener

        override fun addConnectionListener(listener: RelayConnectionListener) {
            captured = listener
        }
    }

    @Test
    fun theOldClientsLateEndKeepsTheNewOnesLogin() {
        val url = NormalizedRelayUrl("wss://relay.example/")
        val client = CapturingClient()
        val authenticator = RelayAuthenticator(client = client, signWithAllLoggedInUsers = { _, _, _ -> emptyList() })
        val old = FakeRelayClient(url, connected = false)
        val new = FakeRelayClient(url, connected = false)

        client.captured.onConnecting(old)
        client.captured.onConnecting(new)
        client.captured.onDisconnected(old)
        assertTrue(url in authenticator.authStateFlow.value, "the new connection still has its login state")

        client.captured.onDisconnected(new)
        assertFalse(url in authenticator.authStateFlow.value)
    }
}
