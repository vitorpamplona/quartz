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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.testing.RelayClientTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.test.assertEquals

class EphemeralListenersTest : RelayClientTest() {
    private val signer = NostrSignerInternal(KeyPair())

    private suspend fun publish(
        kind: Int,
        content: String,
    ): PublishResult {
        val event: Event = signer.sign(Event.build(kind, content) {})
        return client.publishAndCollectResults(event, setOf(defaultRelayUrl)).getValue(defaultRelayUrl)
    }

    private suspend fun listenTo(kind: Int) {
        val listening = CompletableDeferred<Unit>()
        client.subscribe(
            "listener-$kind",
            mapOf(defaultRelayUrl to listOf(Filter(kinds = listOf(kind)))),
            object : SubscriptionListener {
                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    listening.complete(Unit)
                }
            },
        )
        withTimeout(5_000) { listening.await() }
    }

    @Test
    fun theSenderHearsWhetherAnyoneListened() =
        runBlocking {
            defaultRelay.server.reportEphemeralListeners = true
            listenTo(21_000)

            val muted = publish(20_500, "to nobody")
            assertEquals(false, muted.accepted)
            assertEquals("mute: no one was listening for this", muted.message)

            val heard = publish(21_000, "to one")
            assertEquals(true, heard.accepted)
            assertEquals("broadcasted to 1", heard.message)

            // A stored event is stored whoever listens.
            assertEquals(true, publish(1, "a note").accepted)
        }

    @Test
    fun byDefaultTheOkSaysNothing() =
        runBlocking {
            val result = publish(20_500, "to nobody")
            assertEquals(true, result.accepted)
            assertEquals("", result.message)
        }
}
