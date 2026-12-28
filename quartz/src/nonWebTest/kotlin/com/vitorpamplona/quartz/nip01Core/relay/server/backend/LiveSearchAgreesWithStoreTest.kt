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
package com.vitorpamplona.quartz.nip01Core.relay.server.backend

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * [LiveSearch] against the store it stands in for: whatever search a client sends, the store answers
 * it without an error, and no event the store finds is one the live side would have kept back.
 */
class LiveSearchAgreesWithStoreTest {
    private val words =
        listOf(
            "bitcoin",
            "Bitcoin",
            "cafe",
            "caf\u00E9",
            "CAF\u00C9",
            "cafe\u0301",
            "bar",
            "b\u00E4r",
            "b\u00F6r",
            "\u039F\u0394\u039F\u03A3",
            "\u03BF\u03B4\u03BF\u03C2",
            "\u03AC",
            "\u03B1",
            "\u0439",
            "\u0438",
            "\u0401",
            "\u0435",
            "\u0130",
            "i",
            "\u0131",
            "\u00DF",
            "ss",
            "\u00F8",
            "o",
            "\u65E5\u672C",
            "\u65E5\u672C\u8A9E",
            "\uD55C\uAD6D",
            "\uD835\uDC01\uD835\uDC22",
            "\uD840\uDC00",
            "\uD83D\uDE80",
            "\u26A1",
            "\u00BD",
            "\u00B2",
            "\u2167",
            "\u0939\u093F\u0902\u0926\u0940",
            "\u05E9\u05C1\u05B8",
            "\u0E44\u0E17\u0E22",
            "\u0645\u064F",
            "1",
            "42",
            "x",
            "\uFB01",
            "\u00AA",
            "\u1FB3",
            "\u01C4",
            "\u01C6",
            "\u00A0",
            "\uE000",
        )
    private val separators = listOf(" ", " ", " ", "", "-", ".", "_", "'", "/", "+", "\n", ",")
    private val syntax = listOf("\"", "\"", "-", "*", "(", ")", " OR ", " AND ", " NOT ", "NEAR(", "^", "+", ":", "{", "}", "'", "\u0000", "a:b", ";", "%")

    private fun Random.text() =
        buildString {
            repeat(1 + nextInt(4)) { append(words.random(this@text)).append(separators.random(this@text)) }
        }

    private fun Random.search() =
        buildString {
            repeat(1 + nextInt(3)) {
                if (nextInt(3) == 0) append(syntax.random(this@search))
                append(words.random(this@search)).append(separators.random(this@search))
                if (nextInt(5) == 0) append(syntax.random(this@search))
            }
        }

    // 3 s on the JVM and Linux; CI's iOS simulator runs heavy tests over ten times slower, past runTest's one minute.
    @Test
    fun noSearchFailsAndNoneLosesALiveEvent() =
        runTest(timeout = 10.minutes) {
            val random = Random(7)
            val store = EventStore(dbName = null)
            val events = List(400) { EventFactory.create<Event>(it.toString(16).padStart(64, '0'), "a".repeat(64), 1_000L + it, 1, emptyArray(), random.text(), "0".repeat(128)) }
            store.batchInsert(events)
            val split = events.associate { it.id to LiveSearch.wordsOf(it) }
            var found = 0
            val lost = LinkedHashSet<String>()
            repeat(ROUNDS) {
                val search = random.search()
                val stored = store.query<Event>(Filter(kinds = listOf(1), search = search))
                val live = LiveSearch.of(search) ?: return@repeat
                found += stored.size
                stored.forEach { if (!live.matches(split[it.id])) lost.add("[$search] on [${it.content}]") }
            }
            assertEquals(emptyList(), lost.sortedBy { it.length }.take(40))
            assertEquals(true, found > 1_000, "the searches found too little to say anything: $found")
            store.close()
        }

    private companion object {
        const val ROUNDS = 40_000
    }
}
