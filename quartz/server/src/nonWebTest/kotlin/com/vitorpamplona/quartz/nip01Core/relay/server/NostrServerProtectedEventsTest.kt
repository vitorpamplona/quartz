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
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OptionalAuthPolicy
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip70ProtectedEvts.tags.ProtectedTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NIP-70: an event tagged `["-"]` is published only by its author. The relay rejects it unless
 * the connection authenticated (NIP-42) as that author, whatever the policy stack allows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NostrServerProtectedEventsTest {
    private val author = NostrSignerSync()
    private val someoneElse = NostrSignerSync()
    private val relayUrl = NormalizedRelayUrl("wss://relay.example.com/")

    private fun note(protected: Boolean): Event =
        author.sign(
            TimeUtils.now(),
            1,
            if (protected) arrayOf(ProtectedTag.assemble()) else emptyArray(),
            "hello members of the secret group",
        )

    private class Connection(
        val server: NostrServer,
    ) {
        val messages = mutableListOf<String>()
        val session = server.connect { messages.add(it) }
        val challenge = (OptimizedJsonMapper.fromJsonToMessage(messages[0]) as AuthMessage).challenge

        fun oks() = messages.filter { it.startsWith("[\"OK\"") }
    }

    // OptionalAuthPolicy sends a challenge and lets anyone write: the NIP-70 rule is the only gate.
    private fun TestScope.connect() =
        Connection(
            NostrServer(
                store = EventStore(null),
                policyBuilder = { OptionalAuthPolicy(relayUrl) },
                parentContext = UnconfinedTestDispatcher(testScheduler),
            ),
        )

    private suspend fun Connection.authAs(signer: NostrSignerSync) {
        val auth: RelayAuthEvent =
            signer.sign(
                TimeUtils.now(),
                RelayAuthEvent.KIND,
                arrayOf(arrayOf("relay", relayUrl.url), arrayOf("challenge", challenge)),
                "",
            )
        session.receive(OptimizedJsonMapper.toJson(AuthCmd(auth)))
    }

    private suspend fun Connection.publish(event: Event): String {
        val before = oks().size
        session.receive("""["EVENT",${event.toJson()}]""")
        return oks().drop(before).single()
    }

    @Test
    fun anUnprotectedEventNeedsNoAuth() =
        runTest {
            val c = connect()
            assertTrue(c.publish(note(protected = false)).contains(",true,"))
            c.server.close()
        }

    @Test
    fun aProtectedEventIsRejectedBeforeAuth() =
        runTest {
            val c = connect()
            val ok = c.publish(note(protected = true))
            assertTrue(ok.contains(",false,\"auth-required:"), ok)
            c.server.close()
        }

    @Test
    fun theAuthorCanPublishTheirProtectedEventAfterAuth() =
        runTest {
            val c = connect()
            c.authAs(author)
            assertTrue(c.oks().single().contains(",true,"))

            assertTrue(c.publish(note(protected = true)).contains(",true,"))
            c.server.close()
        }

    @Test
    fun someoneElseCannotRepublishIt() =
        runTest {
            val c = connect()
            c.authAs(someoneElse)
            assertEquals(1, c.oks().size)

            val ok = c.publish(note(protected = true))
            assertTrue(ok.contains(",false,\"auth-required:"), ok)
            c.server.close()
        }
}
