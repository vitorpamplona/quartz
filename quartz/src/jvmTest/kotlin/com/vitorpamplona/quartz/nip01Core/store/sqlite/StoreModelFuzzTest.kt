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
import com.vitorpamplona.quartz.nip01Core.core.addressTagOrNull
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.core.supersedes
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.owner
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Random writes, deletions, maintenance and reopens, against a list that follows the store rules in
 * the plainest way there is. After every step both must hold the same events and answer the same
 * filters. `-Dfuzz.seeds=500` runs it longer; a failure names its seed.
 */
class StoreModelFuzzTest {
    /** STORE-W and STORE-D, over a list. */
    private class Model {
        val events = ArrayList<Event>()

        private fun Event.deletes(target: Event) =
            this is DeletionRequestEvent &&
                pubKey == target.owner() &&
                target.kind != DeletionRequestEvent.KIND &&
                target.kind != RequestToVanishEvent.KIND

        private fun Event.namesId(id: String) = tags.any { it.size > 1 && it[0] == "e" && it[1] == id }

        private fun Event.namesAddress(address: String?) = address != null && tags.any { it.size > 1 && it[0] == "a" && it[1] == address }

        fun insert(e: Event): Boolean {
            if (e.kind.isEphemeral()) return true
            val address = e.addressTagOrNull()
            if (events.any { it.id == e.id }) return false
            if (events.any { it.deletes(e) && it.createdAt >= e.createdAt && (it.namesId(e.id) || it.namesAddress(address)) }) return false
            if (events.any { it.kind == RequestToVanishEvent.KIND && it.pubKey == e.owner() && it.createdAt >= e.createdAt }) return false
            if (address != null) {
                val stored = events.firstOrNull { it.addressTagOrNull() == address }
                if (stored != null && !e.supersedes(stored)) return false
                events.remove(stored)
            }
            events.add(e)
            events.removeAll { e.deletes(it) && (e.namesId(it.id) || (it.createdAt <= e.createdAt && e.namesAddress(it.addressTagOrNull()))) }
            if (e.kind == RequestToVanishEvent.KIND) events.removeAll { it.owner() == e.pubKey && it.createdAt < e.createdAt }
            return true
        }

        // STORE-F05: `#d` asks for the d of the address, which a replaceable has too.
        private fun dTag(e: Event) = e.addressTagOrNull()?.let { if (e.kind.isAddressable()) e.tags.dTag() else "" }

        fun matches(
            f: Filter,
            e: Event,
        ): Boolean =
            (f.ids == null || e.id in f.ids) &&
                (f.authors == null || e.pubKey in f.authors) &&
                (f.kinds == null || e.kind in f.kinds) &&
                (f.since == null || e.createdAt >= f.since) &&
                (f.until == null || e.createdAt <= f.until) &&
                f.tags.orEmpty().all { (name, values) ->
                    if (name == "d") dTag(e) in values else e.tags.any { it.size > 1 && it[0] == name && it[1] in values }
                } &&
                f.tagsAll.orEmpty().all { (name, values) -> values.all { v -> e.tags.any { it.size > 1 && it[0] == name && it[1] == v } } } &&
                f.search.orEmpty().split(" ").filter { it.isNotEmpty() }.all { word ->
                    e is SearchableEvent && word in e.indexableContent().split(Regex("[^a-z0-9]+"))
                }

        fun query(f: Filter): List<Event> = events.filter { matches(f, it) }.sortedByDescending { it.createdAt }.let { if (f.limit != null) it.take(f.limit) else it }
    }

    private class Generator(
        val rnd: Random,
    ) {
        val authors = List(4) { hex() }
        val made = ArrayList<Event>()

        fun hex() = Hex.encode(rnd.nextBytes(32))

        fun <T> pick(from: List<T>) = from[rnd.nextInt(from.size)]

        fun kind() = pick(KINDS)

        fun address(): String = made.filter { it.kind != 1 }.randomOrNull(rnd)?.addressTagOrNull() ?: "${pick(ADDRESSED)}:${pick(authors)}:${pick(D_TAGS)}"

        private fun word() = pick(WORDS)

        fun event(): Event {
            if (made.isNotEmpty() && rnd.nextInt(8) == 0) return pick(made)
            val kind = kind()
            val tags = ArrayList<Array<String>>()
            when (kind) {
                5 -> {
                    repeat(rnd.nextInt(1, 4)) {
                        tags.add(if (rnd.nextBoolean() || made.isEmpty()) arrayOf("a", address()) else arrayOf("e", pick(made).id))
                    }
                }

                62 -> {
                    tags.add(arrayOf("relay", "ALL_RELAYS"))
                }

                1059 -> {
                    tags.add(arrayOf("p", pick(authors)))
                }

                else -> {
                    if (kind.isAddressable() && rnd.nextInt(8) != 0) tags.add(arrayOf("d", pick(D_TAGS)))
                    repeat(rnd.nextInt(3)) { tags.add(arrayOf(pick(listOf("t", "p", "T")), pick(WORDS + authors))) }
                    if (rnd.nextInt(6) == 0) tags.add(arrayOf("expiration", "99999999999"))
                }
            }
            return EventFactory
                .create<Event>(hex(), if (kind == 1059) hex() else pick(authors), rnd.nextLong(1_000, 1_040), kind, tags.toTypedArray(), List(rnd.nextInt(5)) { word() }.joinToString(" "), "0".repeat(128))
                .also(made::add)
        }

        fun filter(): Filter {
            fun <T> some(make: () -> T) = if (rnd.nextInt(3) == 0) List(rnd.nextInt(1, 4)) { make() } else null
            val tags = HashMap<String, List<String>>()
            some { pick(WORDS + authors) }?.let { tags["t"] = it }
            some { pick(authors) }?.let { tags["p"] = it }
            some { pick(D_TAGS) }?.let { if (rnd.nextBoolean()) tags["d"] = it }
            return Filter(
                ids = if (rnd.nextInt(8) == 0 && made.isNotEmpty()) List(rnd.nextInt(1, 6)) { pick(made).id } else null,
                authors = some { pick(authors) },
                kinds = some { kind() },
                tags = tags.ifEmpty { null },
                tagsAll = if (rnd.nextInt(10) == 0) mapOf("t" to List(rnd.nextInt(1, 3)) { word() }.distinct()) else null,
                since = if (rnd.nextInt(4) == 0) rnd.nextLong(1_000, 1_040) else null,
                until = if (rnd.nextInt(4) == 0) rnd.nextLong(1_000, 1_040) else null,
                limit = if (rnd.nextInt(3) == 0) rnd.nextInt(0, 12) else null,
                search = if (rnd.nextInt(5) == 0) word() + if (rnd.nextBoolean()) " " + word() else "" else null,
            )
        }
    }

    private fun strategy(rnd: Random) =
        DefaultIndexingStrategy(
            indexEventsByCreatedAtAlone = rnd.nextBoolean(),
            indexEventsByPubkeyAlone = rnd.nextBoolean(),
            indexTagsByCreatedAtAlone = rnd.nextBoolean(),
            indexTagsWithKindAndPubkey = rnd.nextBoolean(),
            useAndIndexIdOnOrderBy = rnd.nextBoolean(),
            deferFullTextSearchIndexing = rnd.nextBoolean(),
            maintainLiveNegentropyIndex = true,
        )

    private suspend fun check(
        at: String,
        store: EventStore,
        model: Model,
        g: Generator,
    ) {
        assertEquals(model.events.map { it.id }.sorted(), store.query<Event>(Filter()).map { it.id }.sorted(), "$at: the events stored")
        val live = store.liveNegentropySnapshot(1_000_000)!!
        assertEquals(
            model.events.map { it.createdAt to it.id }.sortedWith(compareBy({ it.first }, { it.second })),
            List(live.size()) { i -> live.getItem(i).let { it.timestamp to it.id.toHexString() } },
            "$at: the live index",
        )
        // With deferred indexing, whoever searches catches up first, as the relay does (STORE-S06).
        do {
            val done = store.ftsCatchUp(g.rnd.nextInt(1, 20))
        } while (!done)
        repeat(4) {
            val f = g.filter()
            val what = "$at: ${f.toJson()} limit=${f.limit}"
            val expected = model.query(f)
            val actual = store.query<Event>(f)
            if (f.limit == null) {
                val missing = expected.filter { e -> actual.none { it.id == e.id } }.map { it.toJson() }
                assertEquals(expected.map { it.id }.sorted(), actual.map { it.id }.sorted(), "$what, missing $missing")
            }
            assertEquals(expected.size, actual.size, what)
            assertEquals(actual.size, actual.distinctBy { it.id }.size, what)
            assertEquals(emptyList(), actual.filter { a -> model.events.none { it.id == a.id } || !model.matches(f, a) }, what)
            // A search picks and orders by relevance.
            if (f.search == null) assertEquals(expected.map { it.createdAt }, actual.map { it.createdAt }, what)
            assertEquals(expected.size, store.count(f), "$what count")
            assertEquals(expected.size, store.snapshotIdsForNegentropy(listOf(f), null).size, "$what snapshot")
        }
        val union = List(g.rnd.nextInt(2, 5)) { g.filter().let { Filter(it.ids, it.authors, it.kinds, it.tags, it.tagsAll, it.since, it.until, null, it.search) } }
        val expected =
            model.events
                .filter { e -> union.any { model.matches(it, e) } }
                .map { it.id }
                .sorted()
        val what = "$at: ${union.map { it.toJson() }}"
        assertEquals(expected, store.query<Event>(union).map { it.id }.sorted(), what)
        assertEquals(expected.size, store.count(union), "$what count")
        assertEquals(expected, store.snapshotIdsForNegentropy(union, null).map { it.id }.sorted(), "$what snapshot")
    }

    private fun run(seed: Long) =
        runBlocking {
            val rnd = Random(seed)
            val g = Generator(rnd)
            val model = Model()
            val dir = Files.createTempDirectory("store-fuzz-").toFile()
            val path = if (rnd.nextInt(3) == 0) null else File(dir, "a.db").absolutePath
            // Deferred and synchronous indexing can't be switched on one file without a reindex (STORE-S06).
            val strategy = strategy(rnd)
            var store = EventStore(path, indexStrategy = strategy)
            try {
                repeat(40) { step ->
                    val op = rnd.nextInt(20)
                    val at = "seed $seed step $step op $op"
                    when (op) {
                        0 -> {
                            if (path != null) {
                                store.close()
                                store = EventStore(path, indexStrategy = strategy)
                            }
                        }

                        1 -> {
                            when (rnd.nextInt(6)) {
                                0 -> store.store.vacuum()
                                1 -> store.store.analyse()
                                2 -> store.optimize()
                                3 -> store.reindexFullTextSearch()
                                4 -> store.ftsCatchUp(rnd.nextInt(1, 10))
                                else -> store.deleteExpiredEvents()
                            }
                        }

                        2 -> {
                            val f = g.filter()
                            val gone = model.query(f).map { it.id }.toSet()
                            // Which of a second's events a limit takes is unspecified.
                            if (f.limit == null) {
                                store.delete(f)
                                if (!f.isEmpty()) model.events.removeAll { it.id in gone }
                            }
                        }

                        3 -> {
                            val batch = List(rnd.nextInt(1, 6)) { g.event() }
                            val failed = runCatching { store.transaction { for (e in batch) insert(e) } }.isFailure
                            val before = ArrayList(model.events)
                            val refused = batch.any { !model.insert(it) }
                            if (refused) {
                                model.events.clear()
                                model.events.addAll(before)
                            }
                            assertEquals(refused, failed, "$at: a transaction with a refused event fails whole")
                        }

                        4 -> {
                            val e = g.event()
                            assertEquals(model.insert(e), runCatching { store.insert(e) }.isSuccess, "$at: ${e.toJson()}")
                        }

                        5 -> {
                            if (rnd.nextInt(6) == 0) {
                                store.store.clearDB()
                                model.events.clear()
                            }
                        }

                        else -> {
                            val batch = List(rnd.nextInt(1, 12)) { g.event() }
                            val outcomes = store.batchInsert(batch)
                            batch.forEachIndexed { i, e ->
                                assertEquals(model.insert(e), outcomes[i] is IEventStore.InsertOutcome.Accepted, "$at: ${outcomes[i]} for ${e.toJson()}")
                            }
                        }
                    }
                    check(at, store, model, g)
                }
            } finally {
                store.close()
                dir.deleteRecursively()
            }
        }

    @Test
    fun aStoreHoldsAndAnswersWhatTheRulesSay() {
        val first = System.getProperty("fuzz.first")?.toLong() ?: 1L
        val seeds = System.getProperty("fuzz.seeds")?.toLong() ?: 25L
        val failures =
            (first until first + seeds)
                .toList()
                .parallelStream()
                .map { seed -> runCatching { run(seed) }.exceptionOrNull()?.let { "$it" } }
                .toList()
                .filterNotNull()
        assertEquals(emptyList(), failures.take(5), "${failures.size} of $seeds seeds failed")
    }

    private companion object {
        // 10500 and 39997: kinds Quartz has no class for.
        val ADDRESSED = listOf(0, 3, 10_002, 10_500, 30_023, 30_000, 39_997)
        val KINDS = listOf(1, 1, 1, 6, 7, 5, 5, 5, 62, 1059, 20_001) + ADDRESSED
        val D_TAGS = listOf("", "x", "y")
        val WORDS = listOf("apple", "banana", "cherry", "date")
    }
}
