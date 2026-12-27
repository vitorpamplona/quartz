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
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A fresh connection replays every subscription and pending EVENT ([NostrClient.syncFilters]).
 * It used to do that from a coroutine, so anything sent directly once the socket was up could
 * reach the relay ahead of a REQ registered while it was opening. NIP-46 makes that fatal:
 * kind 24133 is ephemeral, so a request that reaches the relay before the bunker's REQ is handed
 * to nobody (NostrSignerRemotePrivateZapTest timed out on a loaded iOS simulator this way).
 *
 * The client runs on a paused dispatcher here, so nothing it launches runs: what is on the wire
 * is what was sent inline.
 */
class NostrClientReplayOrderTest {
    private val url = NormalizedRelayUrl("wss://order.example.com/")
    private val note: Event = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("request"))

    @Test
    fun aSubscriptionThatOpensTheConnectionIsSentBeforeWhatFollowsIt() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))

        client.subscribe("bunker", mapOf(url to listOf(Filter(kinds = listOf(24133)))), null)
        client.subscribe("remote", mapOf(url to listOf(Filter(kinds = listOf(24133)))), null)
        client.publish(note, setOf(url))

        val wire = sockets.kinds()
        assertEquals(listOf("REQ:bunker", "REQ:remote"), wire.take(2), "$wire")
        assertTrue(wire.drop(2).all { it.startsWith("EVENT") }, "$wire")
    }

    @Test
    fun aSendMadeWhileTheReplayRunsGoesOutAfterIt() {
        val sockets = RecordingSockets(openOnConnect = false)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))

        // Both registered while the socket is still opening, so only the replay sends them.
        client.subscribe("first", mapOf(url to listOf(Filter(kinds = listOf(1)))), null)
        client.subscribe("second", mapOf(url to listOf(Filter(kinds = listOf(2)))), null)
        assertEquals(emptyList(), sockets.kinds())

        // A publish landing in the middle of the replay, as one from another thread can.
        var published = false
        sockets.onSend = { msg ->
            if (!published && msg.contains("\"first\"")) {
                published = true
                client.publish(note, setOf(url))
            }
        }
        sockets.listener.onOpen(0, false)

        val wire = sockets.kinds()
        val firstEvent = wire.indexOfFirst { it.startsWith("EVENT") }
        assertTrue(published, "the replay sent the first REQ: $wire")
        assertTrue(firstEvent > wire.indexOf("REQ:second"), "the publish waited for the replay: $wire")
    }

    /** Registered while the replay runs, so the replay sends it: the subscribe's own REQ, and the publish's own EVENT, must not follow. */
    @Test
    fun whatTheReplaySentIsNotSentAgain() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        sockets.onSend = {
            sockets.onSend = {}
            client.subscribe("b", mapOf(url to listOf(Filter(kinds = listOf(7)))), null)
            client.publish(note, setOf(url))
        }

        client.subscribe("a", mapOf(url to listOf(Filter(kinds = listOf(1)))), null)

        assertEquals(listOf("REQ:a", "REQ:b", "EVENT:id"), sockets.kinds())
    }

    /** A change made during the replay is not what the replay sent, whatever it sent last for that id. */
    @Test
    fun aChangeMadeDuringTheReplayIsSentAfterIt() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        sockets.onSend = { sent ->
            if ("\"b\"" in sent) {
                sockets.onSend = {}
                client.unsubscribe("b")
                client.subscribe("b", mapOf(url to listOf(Filter(kinds = listOf(7)))), null)
            } else {
                client.subscribe("b", mapOf(url to listOf(Filter(kinds = listOf(7)))), null)
            }
        }

        client.subscribe("a", mapOf(url to listOf(Filter(kinds = listOf(1)))), null)

        assertEquals(listOf("REQ:a", "REQ:b", "CLOSE:b", "REQ:b"), sockets.kinds())
    }

    /** The relay refused the REQ while the replay still ran: asking again is a new REQ, not the replay's. */
    @Test
    fun aReqRefusedDuringTheReplayCanBeAskedAgain() {
        val sockets = RecordingSockets(openOnConnect = false)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        val filters = mapOf(url to listOf(Filter(kinds = listOf(1))))
        client.subscribe("a", filters, null)
        sockets.onSend = {
            sockets.onSend = {}
            runBlocking { sockets.listener.onMessage("""["CLOSED","a","error: busy"]""") }
            client.unsubscribe("a")
            client.subscribe("a", filters, null)
        }

        sockets.listener.onOpen(0, false)

        assertEquals(listOf("REQ:a", "REQ:a"), sockets.kinds())
    }

    /** As above for the retry the client makes itself, after a refusal that states its back-off. */
    @Test
    fun whatIsRetriedAfterABackOffDuringTheReplayIsSent() =
        runBlocking {
            val sockets = RecordingSockets(openOnConnect = false)
            val client = NostrClient(sockets, this)
            client.subscribe("a", mapOf(url to listOf(Filter(kinds = listOf(1)))), null)
            client.publish(note, setOf(url))
            sockets.onSend = { sent ->
                if (sent.startsWith("[\"EVENT")) {
                    sockets.onSend = {}
                    runBlocking {
                        sockets.listener.onMessage("""["CLOSED","a","rate-limited: slow down","20"]""")
                        sockets.listener.onMessage("""["OK","${note.id}",false,"rate-limited: slow down","20"]""")
                    }
                }
            }

            sockets.listener.onOpen(0, false)
            withTimeoutOrNull(3000) { while (sockets.kinds().size < 4) delay(10) }
            val wire = sockets.kinds()
            client.close()

            assertEquals(2, wire.count { it == "REQ:a" }, "$wire")
            assertEquals(2, wire.count { it.startsWith("EVENT") }, "$wire")
        }

    /** An event the relay already answered, published again on purpose, goes out again. */
    @Test
    fun anEventAnsweredDuringTheReplayCanBePublishedAgain() {
        val sockets = RecordingSockets(openOnConnect = false)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        client.publish(note, setOf(url))
        sockets.onSend = {
            sockets.onSend = {}
            runBlocking { sockets.listener.onMessage("""["OK","${note.id}",false,"error: busy"]""") }
            client.publish(note, setOf(url))
        }

        sockets.listener.onOpen(0, false)

        assertEquals(listOf("EVENT:id", "EVENT:id"), sockets.kinds())
    }

    /** A subscription dropped after the replay chose to send it, before it did: the relay must not keep it. */
    @Test
    fun aSubscriptionDroppedAsTheReplaySendsItIsClosed() {
        val sockets = RecordingSockets(openOnConnect = false)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        val listener =
            object : SubscriptionListener {
                override fun filtersForSync(
                    relay: NormalizedRelayUrl,
                    filters: List<Filter>,
                ): List<Filter>? {
                    client.unsubscribe("a")
                    return null
                }
            }
        client.subscribe("a", mapOf(url to listOf(Filter(kinds = listOf(1)))), listener)

        sockets.listener.onOpen(0, false)

        val wire = sockets.kinds()
        assertTrue(wire.isEmpty() || wire == listOf("REQ:a", "CLOSE:a"), "$wire")
    }

    /** A COUNT made as the replay runs is asked once. */
    @Test
    fun aCountTheReplaySentIsNotSentAgain() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        sockets.onSend = {
            sockets.onSend = {}
            client.count("c", mapOf(url to listOf(Filter(kinds = listOf(7)))))
        }

        client.subscribe("a", mapOf(url to listOf(Filter(kinds = listOf(1)))), null)

        assertEquals(listOf("REQ:a", "COUNT:c"), sockets.kinds())
    }
}
