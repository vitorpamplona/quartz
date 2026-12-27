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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What people type in a search box is found, not answered with an FTS5 syntax error (STORE-S04). */
class PlainTextSearchTest {
    private val notes =
        listOf(
            "what's new in C++ today",
            "hello, world!",
            "write to user@example.com",
            "a #nostr meetup, see https://example.com/nostr",
            "bitcoin and lightning",
            "bitcoin spam",
            "plain cats",
        )

    private fun note(i: Int) = TextNoteEvent((i + 1).toString().padStart(64, '0'), "a".repeat(64), 1_000L + i, emptyArray(), notes[i], "0".repeat(128))

    private suspend fun EventStore.found(search: String): Set<String> {
        val filter = Filter(kinds = listOf(1), search = search)
        val found = query<Event>(filter).map { it.content }.toSet()
        // Every path reads the search the same way.
        assertEquals(found.size, count(filter), search)
        assertEquals(found, query<Event>(listOf(filter, Filter(ids = listOf("f".repeat(64))))).map { it.content }.toSet(), search)
        return found
    }

    @Test
    fun searchesThatAreNotFts5SyntaxAreReadAsText() =
        runTest {
            val store = EventStore(dbName = null)
            notes.indices.forEach { store.insert(note(it)) }

            assertEquals(setOf(notes[0]), store.found("what's"))
            assertEquals(setOf(notes[0]), store.found("c++"))
            assertEquals(setOf(notes[1]), store.found("hello, world!"))
            assertEquals(setOf(notes[1]), store.found("(hello"))
            assertEquals(setOf(notes[2]), store.found("user@example.com"))
            assertEquals(setOf(notes[3]), store.found("#nostr"))
            assertEquals(setOf(notes[3]), store.found("https://example.com/nostr"))
            assertEquals(setOf(notes[4]), store.found("bitcoin -spam"))
            assertEquals(setOf(notes[4]), store.found("bitcoin, -spam -\"plain cats\""))
            assertEquals(setOf(notes[1]), store.found("\"hello world"))
            assertEquals(setOf(notes[1]), store.found("hello - world"))
            // An operator with nothing to join is a word like any other.
            assertEquals(setOf(notes[4]), store.found("AND"))
            // No word to look for, or only words to avoid: nothing, and no error.
            for (search in listOf("*", "-", "\"", "+", "\u26A1", "-spam", "OR OR")) assertEquals(emptySet(), store.found(search), search)
            store.close()
        }

    @Test
    fun fts5SyntaxStillWorks() =
        runTest {
            val store = EventStore(dbName = null)
            notes.indices.forEach { store.insert(note(it)) }

            assertEquals(setOf(notes[1], notes[6]), store.found("hello OR cats"))
            assertEquals(setOf(notes[4], notes[5]), store.found("bit*"))
            assertEquals(setOf(notes[4]), store.found("bitcoin NOT spam"))
            assertEquals(setOf(notes[1]), store.found("\"hello world\""))
            assertEquals(setOf(notes[4]), store.found("Bitcoin LIGHTNING"))
            store.close()
        }
}
