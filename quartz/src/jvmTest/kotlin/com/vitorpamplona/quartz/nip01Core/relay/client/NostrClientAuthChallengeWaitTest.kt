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
package com.vitorpamplona.quartz.nip01Core.relay.client

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NIP-42: on a relay whose NIP-11 document says `auth_required`, "Clients SHOULD wait for this
 * challenge before sending `REQ` or `EVENT` messages".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NostrClientAuthChallengeWaitTest {
    private val url = NormalizedRelayUrl("wss://gated.example.com/")
    private val note: Event = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("hi"))
    private val notes = mapOf(url to listOf(Filter(kinds = listOf(1))))

    @Test
    fun everythingWaitsForTheChallenge() =
        runTest {
            val sockets = RecordingSockets(openOnConnect = false)
            val client = NostrClient(sockets, backgroundScope)
            client.expectsAuthChallenge = { it == url }

            client.subscribe("before", notes, null)
            sockets.listener.onOpen(0, false)
            client.publish(note, setOf(url))
            assertEquals(emptyList(), sockets.kinds())

            sockets.listener.onMessage("""["AUTH","challenge"]""")
            assertEquals(listOf("REQ:before", "EVENT:id"), sockets.kinds())

            // Over: what follows goes at once.
            client.subscribe("after", mapOf(url to listOf(Filter(kinds = listOf(7)))), null)
            assertEquals("REQ:after", sockets.kinds().last())
            client.close()
        }

    @Test
    fun aRelayThatNeverChallengesIsNotWaitedForForever() =
        runTest {
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, backgroundScope)
            client.expectsAuthChallenge = { true }

            client.subscribe("sub", notes, null)
            advanceTimeBy(4_000)
            assertEquals(emptyList(), sockets.kinds())
            advanceTimeBy(1_500)
            assertEquals(listOf("REQ:sub"), sockets.kinds())
            client.close()
        }

    @Test
    fun aConnectionLostWhileWaitingReplaysOnceOnTheNext() =
        runTest {
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, backgroundScope)
            client.expectsAuthChallenge = { true }

            client.subscribe("sub", notes, null)
            sockets.listener.onClosed(1006, "gone")
            assertEquals(emptyList(), sockets.kinds())

            client.resetBackoff()
            client.connect()
            sockets.listener.onMessage("""["AUTH","challenge"]""")
            assertEquals(listOf("REQ:sub"), sockets.kinds())
            client.close()
        }

    @Test
    fun aPredicateThatThrowsDoesNotKeepTheRelayFromOpening() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, scope)
            client.expectsAuthChallenge = { error("broken cache") }

            client.subscribe("sub", notes, null)
            assertEquals(listOf("REQ:sub"), sockets.kinds())
            client.close()
            scope.cancel()
        }

    @Test
    fun aFilterThatMatchesNothingIsNotReconciled() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, scope)
            val result = client.negentropySync(url, Filter(authors = emptyList()), idleTimeoutMs = 1_000) {}
            assertEquals(0, result.needCount)
            assertEquals(emptyList(), sockets.kinds())
            client.close()
            scope.cancel()
        }

    @Test
    fun otherRelaysAreNotWaitedFor() =
        runTest {
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, backgroundScope)
            client.subscribe("sub", notes, null)
            assertEquals(listOf("REQ:sub"), sockets.kinds())
            client.close()
        }
}
