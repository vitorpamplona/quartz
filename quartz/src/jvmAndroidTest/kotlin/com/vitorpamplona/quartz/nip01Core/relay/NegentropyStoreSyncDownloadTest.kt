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
package com.vitorpamplona.quartz.nip01Core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropyStoreSync
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegOpenCmd
import com.vitorpamplona.quartz.testing.RelayClientTest
import com.vitorpamplona.quartz.testing.TestRelay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What [NegentropyStoreSync] downloads from a relay that also serves forgeries, by id and by page. */
class NegentropyStoreSyncDownloadTest : RelayClientTest() {
    private val kind1 = Filter(kinds = listOf(1))
    private val signer = NostrSignerSync()

    private class NoNegentropy : PassThroughPolicy() {
        override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> = PolicyResult.Rejected("blocked: no negentropy here")
    }

    private fun downloads(
        relay: TestRelay,
        paged: Boolean,
    ) = runBlocking {
        hub.register(relay)
        val valid = List(600) { signer.sign(TextNoteEvent.build("note $it", createdAt = 1_000L + it)) }
        val forged =
            List(20) {
                val real = signer.sign(TextNoteEvent.build("real $it", createdAt = 5_000L + it))
                Event(real.id, real.pubKey, real.createdAt, real.kind, real.tags, "altered $it", real.sig)
            }
        relay.store.batchInsert(valid + forged)

        EventStore(null).use { local ->
            // Some of it is already here.
            local.batchInsert(valid.take(50))
            val result = withTimeout(60_000) { NegentropyStoreSync(client, local, NegentropyStoreSync.Config(syncDeletions = false, idChunk = 100)).syncGroup(relay.url, kind1) }

            assertNull(result.error)
            assertEquals(paged, result.pagedFallback)
            // A page brings what is already stored too, and counts it: it was verified.
            assertEquals(if (paged) 600 else 550, result.downloaded)
            assertEquals(valid.map { it.id }.toSet(), local.query<Event>(kind1).map { it.id }.toSet())
        }
    }

    @Test
    fun downloadsByIdOnlyWhatVerifies() = downloads(TestRelay(RelayUrlNormalizer.normalize("ws://serves-forgeries/")), paged = false)

    @Test
    fun pagesOnlyWhatVerifiesFromARelayWithoutNegentropy() = downloads(TestRelay(RelayUrlNormalizer.normalize("ws://no-negentropy/"), policyBuilder = { NoNegentropy() }), paged = true)
}
