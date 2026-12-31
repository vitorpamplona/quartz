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
package com.vitorpamplona.quartz.nip01Core.store

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerifyAndInsertTest {
    /** Counts the batches written, or fails them. */
    private class SpyStore(
        val base: IEventStore,
    ) : IEventStore by base {
        var batches = 0
        var failBatches = false

        override suspend fun batchInsert(events: List<Event>): List<IEventStore.InsertOutcome> {
            batches++
            check(!failBatches) { "disk full" }
            return base.batchInsert(events)
        }
    }

    private val signer = NostrSignerSync()

    private fun note(text: String): Event = signer.sign(TextNoteEvent.build(text))

    private fun Event.with(
        content: String = this.content,
        sig: String = this.sig,
    ) = Event(id, pubKey, createdAt, kind, tags, content, sig)

    private fun withStore(test: suspend (SpyStore) -> Unit) =
        runTest {
            val spy = SpyStore(EventStore(null))
            try {
                test(spy)
            } finally {
                spy.close()
            }
        }

    private suspend fun IEventStore.ids() = query<Event>(Filter()).map { it.id }.toSet()

    @Test
    fun aStoredCopyIsAcceptedAndKeptOnce() =
        withStore { store ->
            val a = note("a")
            assertTrue(store.verifyAndInsert(a))
            assertTrue(store.verifyAndInsert(Event.fromJson(a.toJson())))
            assertEquals(listOf(a), store.verifyAndInsertAll(listOf(a)))
            val b = note("b")
            assertEquals(listOf(a, b), store.verifyAndInsertAll(listOf(a, b)))
            assertEquals(setOf(a.id, b.id), store.ids())
        }

    @Test
    fun aForgedCopyOfAStoredEventIsRefused() =
        withStore { store ->
            val a = note("the real one")
            store.verifyAndInsert(a)

            // The stored id and signature on other content, and the stored content under another signature.
            val altered = a.with(content = "send money here")
            val badSignature = a.with(sig = note("other").sig)
            val upperCaseSignature = a.with(sig = a.sig.uppercase())
            for (forged in listOf(altered, badSignature, upperCaseSignature)) {
                assertFalse(store.verifyAndInsert(forged))
                assertEquals(listOf(a), store.verifyAndInsertAll(listOf(forged, a)))
            }
            assertEquals("the real one", store.query<Event>(Filter(ids = listOf(a.id))).single().content)
        }

    @Test
    fun aRowStoredWithoutVerificationVouchesForNothing() =
        withStore { store ->
            // What an import told not to verify, or a trusted mirror, can leave in the store.
            val forged = note("signed").let { Event(it.id, it.pubKey, it.createdAt, it.kind, it.tags, it.content, note("other").sig) }
            store.insert(forged)
            assertFalse(store.verifyAndInsert(forged))
            assertEquals(emptyList(), store.verifyAndInsertAll(listOf(forged, forged)))
        }

    @Test
    fun aBatchKeepsTheValidEventsInOrderAndDropsTheRest() =
        withStore { store ->
            val good = List(40) { note("note $it") }
            val forged = good[3].with(content = "changed")
            val malformedId = Event("ab", signer.pubKey, 1, 1, emptyArray(), "x", good[0].sig)
            val ephemeral = signer.sign<Event>(1000, 20_001, emptyArray(), "typing")

            val offered = good.take(20) + forged + malformedId + ephemeral + good.drop(20)
            assertEquals((good.take(20) + ephemeral + good.drop(20)).map { it.id }, store.verifyAndInsertAll(offered).map { it.id })
            assertEquals(good.map { it.id }.toSet(), store.ids())
            assertEquals(1, store.batches)
        }

    @Test
    fun aDeletedEventIsStillAcceptedAndStaysDeleted() =
        withStore { store ->
            val a = note("a")
            store.verifyAndInsert(a)
            val deletion = signer.sign(DeletionRequestEvent.build(listOf(a)))
            assertEquals(listOf(deletion), store.verifyAndInsertAll(listOf(deletion)))

            assertEquals(listOf(a, deletion), store.verifyAndInsertAll(listOf(a, deletion)))
            assertTrue(store.verifyAndInsert(a))
            assertEquals(setOf(deletion.id), store.ids())
        }

    @Test
    fun aBatchTheStoreCannotWriteFallsBackToSingleInserts() =
        withStore { store ->
            store.failBatches = true
            val events = List(3) { note("n$it") }
            assertEquals(events, store.verifyAndInsertAll(events))
            assertEquals(events.map { it.id }.toSet(), store.ids())
        }
}
