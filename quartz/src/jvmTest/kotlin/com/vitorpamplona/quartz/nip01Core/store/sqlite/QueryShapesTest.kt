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
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Filters anyone can send that took seconds, or failed, whatever SQLite's planner made of them. */
class QueryShapesTest {
    private val stores = listOf(DefaultIndexingStrategy(), DefaultIndexingStrategy(true, true, false, true)).map { EventStore(null, indexStrategy = it) }

    @AfterTest
    fun tearDown() = stores.forEach { it.close() }

    private fun hex(i: Int) = i.toString(16).padStart(64, '0')

    private fun ev(
        id: Int,
        kind: Int = 1,
        content: String = "",
        vararg tags: Array<String>,
    ): Event = EventFactory.create(hex(id), hex(1 + id % 7), id.toLong(), kind, arrayOf(*tags), content, "0".repeat(128))

    /** With and without the statistics `optimize()` collects, which change the planner's mind. */
    private fun onEach(
        events: List<Event>,
        check: suspend (EventStore) -> Unit,
    ) = runBlocking {
        for (store in stores) {
            store.batchInsert(events)
            check(store)
            store.store.analyse()
            check(store)
        }
    }

    /** Started from the headers, the search ran again for every one of them. */
    @Test
    fun aSearchStartsFromItsHits() =
        onEach(List(3_000) { ev(it + 1, 1, "hello world $it", arrayOf("t", "x"), arrayOf("p", hex(it % 5))) }) { store ->
            for (filter in listOf(
                Filter(kinds = listOf(1), since = 2_900, search = "hello", limit = 50),
                Filter(authors = listOf(hex(3)), kinds = listOf(1), search = "hello", limit = 50),
                Filter(ids = List(20) { hex(it + 1) }, search = "hello"),
                Filter(tags = mapOf("t" to listOf("x")), since = 2_900, search = "hello", limit = 50),
                Filter(tags = mapOf("t" to listOf("x"), "p" to listOf(hex(1))), search = "hello", limit = 50),
            )) {
                for (plan in listOf(store.store.planQuery(filter), store.store.planQuery(listOf(filter, filter.copy(search = "world"))))) {
                    val scans = plan.lines().filter { "event_fts" in it || "event_headers" in it || "event_tags" in it }
                    assertTrue("event_fts" in scans.first(), plan)
                }
                assertEquals(
                    store.query<Event>(filter.copy(search = null, limit = null)).size.coerceAtMost(filter.limit ?: Int.MAX_VALUE),
                    store.query<Event>(filter).size,
                )
            }
        }

    @Test
    fun idsAreLookedUpByTheirIndex() =
        onEach(List(3_000) { ev(it + 1) }) { store ->
            for (filter in listOf(
                Filter(ids = List(100) { hex(it * 20 + 1) }, kinds = listOf(1)),
                Filter(ids = listOf(hex(1), hex(8), hex(15)), kinds = listOf(1), authors = listOf(hex(2))),
            )) {
                assertTrue("event_headers_id" in store.store.planQuery(filter), store.store.planQuery(filter))
                assertEquals(filter.ids!!.size, store.query<Event>(filter).size)
                assertEquals(filter.ids.size, store.count(filter))
            }
            assertEquals(0, store.count(Filter(ids = emptyList())))
        }

    @Test
    fun addressesAreLookedUpByTheirIndex() =
        onEach(List(2_000) { ev(it + 1, 1, "", arrayOf("d", "a")) } + List(50) { ev(5_000 + it, 30_023, "", arrayOf("d", if (it < 20) "a" else "b$it")) } + ev(6_000, 0)) { store ->
            val addressed = store.query<Event>(Filter(kinds = listOf(30_023))).filter { e -> e.tags.any { it[1] == "a" } }.map { it.id }
            for (filter in listOf(Filter(tags = mapOf("d" to listOf("a"))), Filter(tags = mapOf("d" to listOf("a")), kinds = listOf(1, 30_023)), Filter(tagsAll = mapOf("d" to listOf("a"))))) {
                assertTrue("addressable_idx" in store.store.planQuery(filter), store.store.planQuery(filter))
                assertEquals(addressed, store.query<Event>(filter).map { it.id })
                assertEquals(addressed.size, store.count(filter))
                assertEquals(addressed.size + 1, store.count(listOf(filter, Filter(kinds = listOf(0)))))
            }
            assertEquals(0, store.count(Filter(tags = mapOf("d" to listOf("a")), kinds = listOf(1))))
            // An empty one is what replaceable events have.
            assertEquals(1, store.count(Filter(tags = mapOf("d" to listOf("")))))
        }

    /** SQLite joins at most 64 tables. */
    @Test
    fun anyNumberOfTagsCanBeRequired() {
        val all = List(200) { "v$it" }
        val letters = ('a'..'z').filter { it != 'd' } + ('A'..'Z')
        onEach(
            listOf(
                ev(1, 1, "", *all.map { arrayOf("t", it) }.toTypedArray()),
                ev(2, 1, "", *all.drop(1).map { arrayOf("t", it) }.toTypedArray()),
                ev(3, 1, "", *letters.map { arrayOf("$it", "x") }.toTypedArray()),
                ev(4, 1, "", *letters.drop(1).map { arrayOf("$it", "x") }.toTypedArray()),
            ),
        ) { store ->
            for (n in listOf(1, 2, 15, 16, 17, 64, 65, 200)) {
                assertEquals(listOf(hex(1)), store.query<Event>(Filter(tagsAll = mapOf("t" to all.take(n)))).map { it.id }, "$n")
                assertEquals(listOf(hex(1)), store.query<Event>(Filter(tags = mapOf("t" to listOf("v0", "v1")), tagsAll = mapOf("t" to all.take(n) + all.take(n)))).map { it.id }, "$n")
            }
            assertEquals(listOf(hex(3)), store.query<Event>(Filter(tags = letters.associate { "$it" to listOf("x", "y") })).map { it.id })
            assertEquals(listOf(hex(3)), store.query<Event>(Filter(tags = letters.associate { "$it" to listOf("x") }, tagsAll = mapOf("Z" to listOf("x")))).map { it.id })
        }
    }

    /** Each bad value logged the whole filter: a 64 KB REQ wrote a gigabyte. */
    @Test
    fun aFilterOfBadValuesLogsOneLine() {
        val out = ByteArrayOutputStream()
        val (stdout, stderr) = System.out to System.err
        System.setOut(PrintStream(out))
        System.setErr(PrintStream(out))
        try {
            Filter(ids = List(5_000) { "a" }, tags = mapOf("p" to List(5_000) { "a" }))
        } finally {
            System.setOut(stdout)
            System.setErr(stderr)
        }
        assertTrue(out.size() < 2_000, "${out.size()}")
    }
}
