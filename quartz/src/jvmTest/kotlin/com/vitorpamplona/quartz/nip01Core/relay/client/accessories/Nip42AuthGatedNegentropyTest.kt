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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * NIP-77 against a relay that requires AUTH. The `NEG-OPEN` beats our AUTH to the relay and is
 * refused, and the client re-sends only REQs after an AUTH, so every sync failed there.
 */
class Nip42AuthGatedNegentropyTest {
    private val relay = AuthGatedRelayHarness.URL
    private val filter = Filter(kinds = listOf(1))

    private fun working() = AuthGatedRelayHarness(signer = NostrSignerInternal(KeyPair()), signDelayMs = 300)

    @Test
    fun aSyncDownloadsOnceTheAuthLands() =
        runBlocking {
            working().use { h ->
                h.preload(5)
                val got = mutableListOf<HexKey>()
                val result = withTimeout(20_000) { h.client.negentropySync(relay, filter, idleTimeoutMs = 5_000) { got.add(it.id) } }
                assertEquals(5, result.downloaded)
                assertEquals(5, got.toSet().size)
            }
        }

    @Test
    fun aReconcileNamesBothSidesOnceTheAuthLands() =
        runBlocking {
            working().use { h ->
                h.preload(3)
                val diff = withTimeout(20_000) { h.client.negentropyReconcileIds(relay, filter, idleTimeoutMs = 5_000) }
                assertEquals(3, diff.needIds.size)
                assertEquals(1, diff.windows)
            }
        }

    /** The best-effort settle swallows the refusal, so it silently did nothing. */
    @Test
    fun deletionsSettleOnceTheAuthLands() =
        runBlocking {
            working().use { h ->
                h.preload(2)
                val store = EventStore(null)
                try {
                    val result = withTimeout(20_000) { h.client.negentropySettleDeletions(relay, filter, store, sendUp = true, applyDown = true, idleTimeoutMs = 5_000) }
                    assertEquals(1, result.rounds)
                } finally {
                    store.close()
                }
            }
        }

    @Test
    fun aSignerThatDeclinesFailsWithTheRelaysReason() =
        runBlocking {
            AuthGatedRelayHarness(signer = null, signDelayMs = 300).use { h ->
                val error = assertFailsWith<NegentropySyncException> { withTimeout(10_000) { h.client.negentropySync(relay, filter, idleTimeoutMs = 3_000) { } } }
                assertTrue("auth-required" in error.detail, error.detail)
                assertEquals(NegentropySyncException.Failure.REFUSED, error.failure)
            }
        }

    /** A signer that never answers can't hold the sync past its own idle window. */
    @Test
    fun aSignerThatNeverAnswersEndsWithTheIdleWindow() =
        runBlocking {
            AuthGatedRelayHarness(signer = NostrSignerInternal(KeyPair()), signDelayMs = 60_000).use { h ->
                assertFailsWith<NegentropySyncException> { withTimeout(10_000) { h.client.negentropySync(relay, filter, idleTimeoutMs = 1_000) { } } }
                Unit
            }
        }

    @Test
    fun aCountSaysWhyItGotNoAnswer() =
        runBlocking {
            AuthGatedRelayHarness(signer = null, signDelayMs = 100).use { h ->
                val result = withTimeout(10_000) { h.client.countDetailed(mapOf(relay to listOf(filter)), idleTimeoutMs = 3_000) }
                assertTrue(result.results.isEmpty())
                assertEquals(CountFailure.Reason.AUTH_REFUSED, result.failures.getValue(relay).reason)
            }
        }
}
