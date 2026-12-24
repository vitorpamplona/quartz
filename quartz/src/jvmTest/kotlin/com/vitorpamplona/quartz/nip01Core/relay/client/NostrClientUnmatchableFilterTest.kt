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

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** NIP-01: "Since such a filter can never match anything, clients SHOULD NOT send empty lists." */
class NostrClientUnmatchableFilterTest {
    private val url = NormalizedRelayUrl("wss://empty.example.com/")

    private class Eoses : SubscriptionListener {
        val relays = mutableListOf<NormalizedRelayUrl>()

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            relays.add(relay)
        }
    }

    @Test
    fun aFilterThatCanMatchNothingIsAnsweredHere() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        val listener = Eoses()

        client.subscribe("none", mapOf(url to listOf(Filter(authors = emptyList()))), listener)

        assertEquals(emptyList(), sockets.kinds())
        assertEquals(listOf(url), listener.relays)
    }

    @Test
    fun onlyTheFiltersThatCanMatchAreSent() {
        val sockets = RecordingSockets(openOnConnect = true)
        val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))
        val listener = Eoses()

        client.subscribe("some", mapOf(url to listOf(Filter(authors = emptyList()), Filter(kinds = listOf(1)))), listener)

        assertEquals(listOf("""["REQ","some",{"kinds":[1]}]"""), sockets.sent.toList())
        assertEquals(emptyList(), listener.relays)
    }

    @Test
    fun theCountOfNothingIsZeroWithoutAsking() =
        runTest {
            val sockets = RecordingSockets(openOnConnect = true)
            val client = NostrClient(sockets, CoroutineScope(StandardTestDispatcher()))

            assertEquals(0, client.count(url, Filter(kinds = emptyList()))?.count)
            assertEquals(emptyList(), sockets.kinds())
        }
}
