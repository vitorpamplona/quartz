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

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Requests that land while another thread is halfway through acting on an earlier one. */
class NostrClientSettleTest {
    private val url = NormalizedRelayUrl("wss://settle.example.com/")
    private val filters = mapOf(url to listOf(Filter(kinds = listOf(1))))

    /** A reconnect asked for as the wait for a quiet moment ends is part of that reconnect, not a second one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aReconnectAskedForAsTheWaitEndsRunsOnce() =
        runTest {
            var dials = 0
            val sockets = RecordingSockets(openOnConnect = true)
            val counting =
                object : WebsocketBuilder {
                    override fun build(
                        url: NormalizedRelayUrl,
                        out: WebSocketListener,
                    ): WebSocket {
                        dials++
                        return sockets.build(url, out)
                    }
                }
            val client = NostrClient(counting, backgroundScope)
            client.subscribe("a", filters, null)
            // The client now waits for 200 ms without a request, and this lands right on the 200th.
            runCurrent()
            launch {
                delay(200)
                client.reconnect(onlyIfChanged = false)
            }
            advanceTimeBy(2_000)
            runCurrent()
            client.close()

            assertEquals(2, dials, "the subscribe's dial and the reconnect's")
        }

    /** The COUNT asked again while its CLOSE was being written has to reach the relay after that CLOSE. */
    @Test
    fun aCountAskedAgainAsItsCloseGoesOutIsSent() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        client.count("c", filters)
        runBlocking { sockets.listener.onMessage("""["COUNT","c",{"count":3}]""") }
        sockets.onSend = {
            sockets.onSend = {}
            client.count("c", filters)
        }

        client.unsubscribe("c")

        assertEquals(listOf("COUNT:c", "CLOSE:c", "COUNT:c"), sockets.kinds())
    }

    /** A relay taken out of a COUNT was sent its CLOSE: put back in, it is asked again. */
    @Test
    fun aRelayPutBackInACountIsAskedAgain() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        client.count("c", filters)
        runBlocking { sockets.listener.onMessage("""["COUNT","c",{"count":3}]""") }

        client.count("c", emptyMap())
        client.count("c", filters)

        assertEquals(listOf("COUNT:c", "CLOSE:c", "COUNT:c"), sockets.kinds())
    }

    /** Relays asked the same filters share one written REQ; one asked something else must not get it. */
    @Test
    fun eachRelayIsSentItsOwnFilters() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        val notes = listOf(Filter(kinds = listOf(1)))
        val lists = listOf(Filter(kinds = listOf(30000)))
        val relays = List(5) { NormalizedRelayUrl("wss://r$it.example.com/") }

        // Dialed first: the subscribe below then writes its REQs itself instead of the replays.
        client.subscribe("dial", relays.associateWith { listOf(Filter(kinds = listOf(0))) }, null)
        sockets.sent.clear()
        client.subscribe("a", relays.withIndex().associate { (i, relay) -> relay to if (i % 2 == 0) notes else lists }, null)

        assertEquals(
            listOf(1, 30000, 1, 30000, 1).map { """["REQ","a",{"kinds":[$it]}]""" },
            sockets.sent.toList(),
        )
    }
}
