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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Filters with no `kinds` on a store whose every index starts with one (the client default): the
 * query names the stored kinds itself instead of scanning the table. Whatever plan runs, the
 * answer is the filter's, so each is checked against the events filtered in Kotlin, on the client
 * strategy and on one with every index.
 */
class NoKindsQueryTest {
    private val sig = "0".repeat(128)

    private fun hex(
        prefix: Int,
        i: Int,
    ) = prefix.toString().padStart(8, '0') + i.toString().padStart(56, '0')

    private val authors = List(8) { hex(1, it) }
    private val people = List(3) { hex(2, it) }
    private val kinds = listOf(1, 4, 7, 1059, 1111, 9735, 30023)

    // Distinct times: the newest N is one exact list.
    private val events =
        List(600) { i ->
            val kind = kinds[(i * 5 + i / 7) % kinds.size]
            val tags = ArrayList<Array<String>>()
            if (i % 3 != 0) tags.add(arrayOf("p", people[i % people.size]))
            if (i % 4 == 0) tags.add(arrayOf("p", people[(i + 1) % people.size]))
            if (i % 5 == 0) tags.add(arrayOf("p", people[i % people.size]))
            if (kind == 30023) tags.add(arrayOf("d", "$i"))
            EventFactory.create<Event>(hex(3, i), authors[(i * 3 + i / 11) % authors.size], 1_000L + (i * 7919L) % 100_003, kind, tags.toTypedArray(), "", sig)
        }

    private val everyIndex =
        DefaultIndexingStrategy(
            indexEventsByCreatedAtAlone = true,
            indexEventsByPubkeyAlone = true,
            indexTagsByCreatedAtAlone = true,
            indexTagsWithKindAndPubkey = true,
        )

    private fun expected(filters: List<Filter>) =
        filters
            .flatMap { f -> events.filter { f.copy(limit = null).match(it) }.sortedByDescending { it.createdAt }.take(f.limit ?: Int.MAX_VALUE) }
            .distinctBy { it.id }
            .sortedByDescending { it.createdAt }
            .map { it.id }

    private val since = 30_000L
    private val until = 70_000L

    private val requests =
        listOf(
            listOf(Filter(limit = 25)),
            listOf(Filter(since = since)),
            listOf(Filter(until = until, limit = 25)),
            listOf(Filter(since = since, until = until)),
            listOf(Filter(authors = authors.take(1), limit = 25)),
            listOf(Filter(authors = authors.take(1))),
            listOf(Filter(authors = authors.take(4), limit = 25)),
            listOf(Filter(authors = authors.take(4), since = since)),
            listOf(Filter(tags = mapOf("p" to people.take(1)), limit = 25)),
            listOf(Filter(tags = mapOf("p" to people.take(1)))),
            listOf(Filter(tags = mapOf("p" to people.take(1)), since = since, until = until)),
            listOf(Filter(tags = mapOf("p" to people.take(2)), limit = 25)),
            listOf(Filter(tags = mapOf("p" to people.take(1)), authors = authors.take(2), limit = 25)),
            listOf(Filter(tags = mapOf("p" to listOf(hex(9, 9))), limit = 25)),
            listOf(Filter(limit = 25), Filter(authors = authors.take(3), limit = 25), Filter(tags = mapOf("p" to people.take(1)), limit = 25)),
            listOf(Filter(kinds = listOf(1, 7), authors = authors.take(3), limit = 25), Filter(kinds = listOf(1), limit = 10)),
        )

    @Test
    fun everyShapeMatchesTheFilter() =
        runTest {
            for (strategy in listOf(DefaultIndexingStrategy(), everyIndex)) {
                val store = EventStore(dbName = null, indexStrategy = strategy)
                store.batchInsert(events)
                for (filters in requests) {
                    val expected = expected(filters)
                    assertEquals(expected, store.query<Event>(filters).map { it.id }, "$filters")
                    assertEquals(expected.size, store.count(filters), "count of $filters")
                    if (filters.size == 1) assertEquals(expected, store.query<Event>(filters[0]).map { it.id }, "$filters")
                    assertEquals(expected.toSet(), store.snapshotIdsForNegentropy(filters).map { it.id }.toSet(), "negentropy of $filters")
                }
                store.close()
            }
        }

    @Test
    fun anEmptyStoreHasNoKindsToName() =
        runTest {
            val store = EventStore(dbName = null)
            for (filters in requests) assertEquals(emptyList(), store.query<Event>(filters))
            store.close()
        }

    /** Statistics must not talk SQLite out of the per-range plans: a relay refreshes them periodically. */
    @Test
    fun noShapeScansTheTable() =
        runTest {
            val home = Filter(kinds = listOf(1, 6, 30023), authors = authors, limit = 25)
            val shapes =
                listOf(
                    Filter(limit = 25),
                    Filter(since = since),
                    Filter(authors = authors.take(1), limit = 25),
                    Filter(authors = authors, limit = 25),
                    Filter(tags = mapOf("p" to people.take(1)), limit = 25),
                    home,
                )
            val store = EventStore(dbName = null)
            store.batchInsert(events)
            repeat(2) { analysed ->
                for (filter in shapes) {
                    val plan = store.store.planQuery(filter)
                    assertTrue("SCAN event_headers" !in plan && "SCAN event_tags" !in plan, "analysed=$analysed $filter\n$plan")
                }
                assertTrue("COVERING INDEX query_by_kind_pubkey_created" in store.store.planQuery(home), store.store.planQuery(home))
                assertTrue("COVERING INDEX query_by_kind_pubkey_created" in store.store.planQuery(listOf(home, Filter(kinds = listOf(7), limit = 5))))
                store.store.analyse()
            }
            store.close()
        }
}
