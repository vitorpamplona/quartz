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
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A NIP-50 REQ gets the same events live as it would from the store: its `search` keeps applying after EOSE. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSearchTest {
    private val notes =
        listOf(
            "bitcoin is up",
            "cats and dogs",
            "Bitcoin, lightning and a caf\u00E9",
            "bitcoins everywhere",
            "what's new",
            "a cafe\u0301 with cats",
            "hello world",
        )

    private fun note(i: Int) = TextNoteEvent((i + 1).toString().padStart(64, '0'), "a".repeat(64), 1_000L + i, emptyArray(), notes[i], "0".repeat(128))

    /** Hides that the store is Quartz's, as any other implementation. */
    private class OtherStore(
        inner: IEventStore,
    ) : IEventStore by inner

    private fun liveNotes(
        filter: String,
        wrap: (IEventStore) -> IEventStore = { it },
    ): Set<String> {
        val live = HashSet<String>()
        runTest {
            val server = NostrServer(wrap(EventStore(null)), { EmptyPolicy }, UnconfinedTestDispatcher(testScheduler))
            val session = server.connect { if (it.startsWith("[\"EVENT\"")) live.add(OptimizedJsonMapper.fromJson(it.removePrefix("[\"EVENT\",\"s\",").dropLast(1)).content) }
            session.receive("""["REQ","s",$filter]""")
            notes.indices.forEach { i -> server.ingest(note(i), skipVerify = true) { } }
            testScheduler.advanceUntilIdle()
            server.close()
        }
        return live
    }

    private fun storedNotes(search: String): Set<String> {
        val stored = HashSet<String>()
        runTest {
            val store = EventStore(null)
            notes.indices.forEach { store.insert(note(it)) }
            store.query<Event>(Filter(kinds = listOf(1), search = search)).forEach { stored.add(it.content) }
            store.close()
        }
        return stored
    }

    @Test
    fun aLiveSearchFindsWhatTheStoreWould() {
        for (search in listOf("bitcoin", "BITCOIN lightning", "bit*", "cafe", "caf\u00E9", "what's", "hello, world", "\"hello world\"", "\"world hello\"", "cats -dogs", "nothing", "*", "bitcoin language:en")) {
            val query = search.replace("\"", "\\\"")
            assertEquals(storedNotes(search), liveNotes("""{"kinds":[1],"search":"$query"}"""), search)
        }
    }

    @Test
    fun aSearchThatConstrainsNothingLetsEverythingThrough() {
        assertEquals(notes.toSet(), liveNotes("""{"kinds":[1],"search":"include:spam"}"""))
        assertEquals(notes.toSet(), liveNotes("""{"kinds":[1],"search":""}"""))
        // Another filter of the same REQ still matches on its own.
        assertEquals(notes.toSet(), liveNotes("""{"kinds":[1],"search":"bitcoin"},{"kinds":[1]}"""))
    }

    @Test
    fun anotherStoresSearchIsLeftToIt() {
        assertEquals(notes.toSet(), liveNotes("""{"kinds":[1],"search":"bitcoin"}""", ::OtherStore))
    }
}
