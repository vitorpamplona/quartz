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
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An event is stored char for char or its signature stops verifying. SQLite's UTF-16 conversion
 * drops a leading byte order mark and replaces U+FFFE, U+FFFF and unpaired surrogates.
 */
class EventTextRoundTripTest {
    private val signer = NostrSignerSync()

    private val texts =
        mapOf(
            "byte order mark" to "\uFEFFhello",
            "inner byte order mark" to "a\uFEFFb",
            "noncharacters" to "a\uFFFE\uFFFF",
            "lone high surrogate" to "a${Char(0xD800)}b",
            "lone low surrogate" to "${Char(0xDC00)}b",
            "swapped surrogates" to "${Char(0xDC00)}${Char(0xD800)}",
            "emoji" to "\uD83D\uDE00",
            "nul and controls" to "a\u0000b\u0001\u001F\u007F",
            "quotes" to "\"\\/\n",
            "looks like the escape" to "[[\"x\"]]",
            "empty" to "",
        )

    @Test
    fun everyReadPathReturnsTheTextThatWasSigned() =
        runTest {
            val store = EventStore(dbName = null)
            var at = 1_700_000_000L
            for ((name, text) in texts) {
                val inContent = signer.sign<Event>(at++, 1, emptyArray(), text)
                val inTags = signer.sign<Event>(at++, 1, arrayOf(arrayOf("t", text), arrayOf("x", text, text)), "ok")
                for (event in listOf(inContent, inTags)) {
                    store.insert(event)
                    val filter = Filter(ids = listOf(event.id))

                    val typed = store.query<Event>(filter).single()
                    assertEquals(event.content, typed.content, name)
                    assertTrue(typed.verify(), "$name, decoded")

                    // What a relay sends: the raw row, as JSON, through UTF-8.
                    val json = StringBuilder()
                    store.rawQuery(listOf(filter)) { it.appendJsonObjectTo(json) }
                    val sent = OptimizedJsonMapper.fromJson(json.toString().encodeToByteArray().decodeToString())
                    assertTrue(sent.verify(), "$name, raw")
                }
            }
            store.close()
        }

    @Test
    fun aRebuiltSearchIndexStillFindsSuchAnEvent() =
        runTest {
            val store = EventStore(dbName = null)
            val event = signer.sign<Event>(1_700_000_000L, 1, emptyArray(), "\uFEFFbitcoin \uFFFF")
            store.insert(event)
            store.reindexFullTextSearch()
            assertEquals(listOf(event.id), store.query<Event>(Filter(search = "bitcoin")).map { it.id })
            store.close()
        }
}
