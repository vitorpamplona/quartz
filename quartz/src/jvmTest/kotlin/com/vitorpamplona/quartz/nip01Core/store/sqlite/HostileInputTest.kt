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
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Events and searches as anyone may send them to a relay. */
class HostileInputTest {
    private val store = EventStore(null)

    @AfterTest
    fun tearDown() = store.close()

    private var next = 1

    private fun hex(i: Int) = i.toString(16).padStart(64, '0')

    private fun ev(
        createdAt: Long,
        kind: Int,
        content: String = "",
        vararg tags: Array<String>,
    ): Event = EventFactory.create(hex(1_000 + next++), hex(1), createdAt, kind, arrayOf(*tags), content, "0".repeat(128))

    private suspend fun found(search: String): Int {
        val f = Filter(search = search)
        val n = store.query<Event>(f).size
        assertEquals(n, store.count(f), search)
        assertEquals(n, store.query<Event>(listOf(f, Filter(ids = listOf(hex(0))))).size, search)
        assertEquals(n, store.query<Event>(Filter(search = search, tags = mapOf("t" to listOf("x")), limit = 10)).size, search)
        assertEquals(n, store.snapshotIdsForNegentropy(listOf(f), null).size, search)
        return n
    }

    @Test
    fun anythingTypedInASearchIsASearch() =
        runBlocking {
            store.insert(ev(1, 1, "it's foo-bar, said #bitcoin's @fiatjaf at vitor.com: c++ is 50% done. gm! 日本", arrayOf("t", "x")))

            for (s in listOf("it's", "foo-bar", "#bitcoin", "@fiatjaf", "vitor.com", "c++", "50%", "gm!", "gm !", "gm ⚡", "\"foo bar", "bar, said", "日本", "GM (foo", "gm)", "gm AND", "OR gm", "http://vitor.com")) {
                assertEquals(if (s in listOf("gm AND", "OR gm", "http://vitor.com")) 0 else 1, found(s), s)
            }
            for (s in listOf("!", "*", "(", "()", "AND", "\u0000", "^", "-gm", "\"\"", "bar-foo", "gm -done", "gm -\"foo bar\"")) assertEquals(0, found(s), s)
        }

    @Test
    fun aSearchExpressionStillIsOne() =
        runBlocking {
            store.insert(ev(1, 1, "alpha beta gamma", arrayOf("t", "x")))
            val matching = listOf("alpha beta", "alph*", "\"alpha be\"*", "\"beta gamma\"", "zeta OR beta", "alpha NOT zeta", "(zeta OR beta) gamma", "alpha (beta gamma)", "(alpha) (beta)", "alpha AND (zeta OR gamma)", "alpha -zeta", "(zeta OR alpha) -\"alpha gamma\"")
            val not = listOf("alpha zeta", "alph", "\"alpha gamma\"", "alpha NOT beta", "(zeta OR beta) zeta", "alpha -beta", "zeta OR alpha -gamma")
            assertEquals(matching.associateWith { 1 }, matching.associateWith { found(it) })
            assertEquals(not.associateWith { 0 }, not.associateWith { found(it) })
        }

    /** Each part of a search applies where it was written, and one with nothing to index nowhere. */
    @Test
    fun aGroupMeansWhatItSays() =
        runBlocking {
            store.insert(ev(1, 1, "alpha beta gamma \uD835\uDCC8\uD835\uDCC5\uD835\uDCB6\uD835\uDCC2 \u2460", arrayOf("t", "x")))
            val matching = listOf("alpha -(zeta)", "alpha -(beta zeta)", "alpha NOT (zeta OR eta)", "(zeta -beta) OR gamma", "alpha OR -beta", "zeta OR (alpha -eta)", "alpha (beta) ?", "(alpha) & (beta)", "alpha (\u26A1)", "alpha AND \u26A1", "alpha -\u26A1", "\uD835\uDCC8*", "\u2460")
            val not = listOf("alpha -(beta)", "alpha -(beta gamma)", "alpha -(zeta OR beta)", "alpha NOT -beta", "(alpha -beta) OR zeta", "alpha -\uD835\uDCC8\uD835\uDCC5\uD835\uDCB6\uD835\uDCC2", "alpha -\u2460", "(\u26A1)", "alpha -(zeta OR -eta)", "alpha -(-zeta)")
            assertEquals(matching.associateWith { 1 }, matching.associateWith { found(it) })
            assertEquals(not.associateWith { 0 }, not.associateWith { found(it) })

            store.delete(Filter(search = "alpha -(beta)"))
            assertEquals(1, store.count(Filter()))
        }

    @Test
    fun noSearchFails() =
        runBlocking {
            store.insert(ev(1, 1, "alpha beta gamma", arrayOf("t", "x")))
            val rnd = Random(7)
            val parts = listOf("alpha", "beta", "AND", "OR", "NOT", "NEAR", "(", ")", "\"", "*", "-", "+", "^", ":", "{", "}", ",", "'", ";", "\\", " ", " ", " ", "\u0000", "\uD800", "⚡", "é", "1")
            repeat(5_000) { found(List(rnd.nextInt(1, 12)) { parts[rnd.nextInt(parts.size)] }.joinToString("")) }
            found("(".repeat(5_000) + "alpha" + ")".repeat(5_000))
            found("alpha OR ".repeat(300) + "alpha")
            found("alpha ".repeat(3_000))
            found("-alpha ".repeat(300) + "alpha")
            assertEquals(1, found("alpha" + " NOT zeta".repeat(400)))
            for (depth in 1..40) found("alpha OR beta AND gamma NOT (".repeat(depth) + "zeta")
            // Within the limits, FTS5 takes the most of everything.
            assertEquals(1, found("alpha " + (1..120).joinToString(" ") { "-w$it" }))
            assertEquals(1, found((1..120).joinToString(" OR ") { "(alpha -w$it)" }))
            assertEquals(1, found("(alpha -(zeta OR eta) (beta OR zeta) ".repeat(7)))
            // Past them, a search finds nothing rather than more than it asked for.
            assertEquals(0, found("alpha " + (1..200).joinToString(" ") { "-w$it" }))
            assertEquals(0, found((1..20).joinToString(" OR ") { "alph$it*" } + " OR alpha"))
            Unit
        }

    @Test
    fun aKindWithNoClassIsReplacedAndDeletedLikeAnyOther() =
        runBlocking {
            for ((kind, d) in listOf(39_997 to "x", 39_997 to "", 10_500 to "")) {
                val tags = if (d.isEmpty()) emptyArray() else arrayOf(arrayOf("d", d))
                val old = ev(10, kind, "old", *tags)
                val new = ev(20, kind, "new", *tags)
                store.batchInsert(listOf(old, new, ev(15, 39_997, "other", arrayOf("d", "y"))))
                val here = Filter(kinds = listOf(kind), tags = mapOf("d" to listOf(d)))
                assertEquals(listOf(new.id), store.query<Event>(here).map { it.id })
                assertIs<IEventStore.InsertOutcome.Rejected>(store.batchInsert(listOf(old)).single())

                store.insert(ev(30, 5, "", arrayOf("a", "$kind:${hex(1)}:$d")))
                assertEquals(0, store.count(here))
                assertIs<IEventStore.InsertOutcome.Rejected>(store.batchInsert(listOf(new)).single())
                assertEquals(1, store.count(Filter(kinds = listOf(39_997), tags = mapOf("d" to listOf("y")))))
            }
        }

    /** What a kind 5 deletes is what it blocks: neither, for an address no event has. */
    @Test
    fun aReplaceableIsNotDeletedByAnAddressWithADTag() =
        runBlocking {
            val relays = ev(10, 10_002)
            store.batchInsert(listOf(relays, ev(30, 5, "", arrayOf("a", "10002:${hex(1)}:x"))))
            assertEquals(1, store.count(Filter(ids = listOf(relays.id))))
        }

    @Test
    fun contentComesBackAsItWas() =
        runBlocking {
            for (content in listOf("\uFEFFbom", "\uFEFF", "\uFEFF\uFEFF", "a\uFEFF", "a\u0000b", "\u0000", "", "😀")) {
                val e = ev(10, 1, content, arrayOf("t", content))
                store.insert(e)
                val f = Filter(ids = listOf(e.id))
                assertEquals(content, store.query<Event>(f).single().content)
                assertEquals(content, store.query<Event>(f).single().tags[0][1])
            }
            // SQLite reads U+FFFE and U+FFFF as U+FFFD. The rest of the text must survive.
            val e = ev(10, 1, "\uFFFEab")
            store.insert(e)
            assertEquals("\uFFFDab", store.query<Event>(Filter(ids = listOf(e.id))).single().content)
        }

    @Test
    fun aDeletionMayNameMoreThanOneStatementHolds() =
        runBlocking {
            val notes = List(3) { ev(10, 1) }
            val article = ev(10, 30_023, "", arrayOf("d", "last"))
            store.batchInsert(notes + article)
            val ids = List(40_000) { arrayOf("e", hex(1_000_000 + it)) } + notes.map { arrayOf("e", it.id) }
            val addresses = List(3_000) { arrayOf("a", "${30_000 + it}:${hex(1)}:x") } + listOf(arrayOf("a", "30023:${hex(1)}:last"))
            assertEquals(listOf(IEventStore.InsertOutcome.Accepted), store.batchInsert(listOf(ev(20, 5, "", *(ids + addresses).toTypedArray()))))
            assertEquals(0, store.count(Filter(kinds = listOf(1, 30_023))))
        }
}
