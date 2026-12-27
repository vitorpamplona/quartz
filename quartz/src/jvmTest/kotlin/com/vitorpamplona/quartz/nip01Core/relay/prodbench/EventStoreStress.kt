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
package com.vitorpamplona.quartz.nip01Core.relay.prodbench

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.store.sqlite.DefaultIndexingStrategy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.ln
import kotlin.math.pow

/**
 * Stress harness for the file-backed SQLite [EventStore]: a deterministic, skewed corpus (a few
 * prolific authors, hot threads, long `p` lists in kind 3s, replaceable churn), a battery of the
 * filters clients really send, the write paths, and readers racing a writer.
 *
 * A `main`, not a test, so two builds can be compared on one database file:
 * ```
 * EventStoreStressKt build <db> <events> <client|relay>
 * EventStoreStressKt query <db> <client|relay> [rounds] [only]   # latency + a digest of the rows
 * EventStoreStressKt write <db> <client|relay>                   # mutates the file: pass a copy
 * EventStoreStressKt mixed <db> <client|relay> [seconds]         # mutates the file: pass a copy
 * ```
 * `-Dstress.analyze=1` runs ANALYZE before `query`; `-Dstress.pragmas="…;…"` adds pragmas.
 */
object StressCorpus {
    const val AUTHORS = 20_000
    const val BASE = 1_700_000_000L
    private const val HEX = "0123456789abcdef"
    private val SIG = "0".repeat(128)
    private val WORDS =
        (
            "bitcoin nostr relay zap lightning freedom coffee morning build protocol client wallet block miner node " +
                "privacy signal music art photo travel food garden running book film code kotlin rust android phone network"
        ).split(" ") + List(4000) { "w" + it.toString(36) }

    fun mix(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun hex64(
        salt: Long,
        index: Int,
    ): String {
        val out = CharArray(64)
        for (w in 0 until 4) {
            val v = mix(salt * 1_000_003 + index.toLong() * 4 + w)
            for (b in 0 until 8) {
                val byte = ((v ushr (b * 8)) and 0xFF).toInt()
                out[(w * 8 + b) * 2] = HEX[byte ushr 4]
                out[(w * 8 + b) * 2 + 1] = HEX[byte and 0xF]
            }
        }
        return String(out)
    }

    /** A per-event random stream. */
    class Rnd(
        var s: Long,
    ) {
        fun next(): Long {
            s = mix(s)
            return s and Long.MAX_VALUE
        }

        fun below(n: Int): Int = (next() % n).toInt()

        fun unit(): Double = (next() ushr 10).toDouble() / (1L shl 53)

        /** Skewed toward 0: index of a popular author, word or note. */
        fun skewed(n: Int): Int = minOf(n - 1, (n * unit().pow(3.0)).toInt())
    }

    fun author(i: Int) = hex64(3, i)

    fun id(i: Int) = hex64(7, i)

    fun time(i: Int): Long = BASE + i * 3L + (mix(i * 31L) and 0xFF) % 60

    fun kind(i: Int): Int {
        val r = ((mix(i * 7919L) and Long.MAX_VALUE) % 1000).toInt()
        return when {
            r < 330 -> 7
            r < 580 -> 1
            r < 650 -> 6
            r < 740 -> 9735
            r < 790 -> 1059
            r < 820 -> 4
            r < 845 -> 3
            r < 875 -> 0
            r < 895 -> 10002
            r < 905 -> 30023
            r < 940 -> 1111
            r < 970 -> 30078
            r < 975 -> 1984
            r < 980 -> 5
            r < 990 -> 9802
            else -> 20
        }
    }

    /** A note at or before [from], recent ones much more likely. */
    private fun recentNote(
        from: Int,
        rnd: Rnd,
    ): Int {
        var j = from - 1 - (-ln(1.0 - rnd.unit()) * 5_000).toInt()
        while (j > 0 && kind(j) != 1) j--
        return maxOf(0, j)
    }

    fun authorOf(i: Int): Int = Rnd(i * 104_729L).skewed(AUTHORS)

    private fun text(
        rnd: Rnd,
        words: Int,
    ) = buildString {
        repeat(words) {
            if (it > 0) append(' ')
            append(WORDS[rnd.skewed(WORDS.size)])
        }
    }

    fun event(i: Int): Event {
        val rnd = Rnd(i * 15_485_863L)
        val kind = kind(i)
        var pubkey = author(authorOf(i))
        val tags = ArrayList<Array<String>>()
        var content = ""

        fun p(a: Int) = tags.add(arrayOf("p", author(a)))
        when (kind) {
            1, 1111 -> {
                if (rnd.below(10) < 6) {
                    val root = recentNote(i, rnd)
                    tags.add(arrayOf("e", id(root), "", "root"))
                    p(authorOf(root))
                    if (rnd.below(2) == 0) {
                        val reply = recentNote(i, rnd)
                        tags.add(arrayOf("e", id(reply), "", "reply"))
                        p(authorOf(reply))
                    }
                }
                repeat(rnd.below(4)) { tags.add(arrayOf("t", WORDS[rnd.skewed(200)])) }
                content = text(rnd, 5 + rnd.below(60))
            }

            7, 6 -> {
                val target = recentNote(i, rnd)
                tags.add(arrayOf("e", id(target)))
                p(authorOf(target))
                tags.add(arrayOf("k", "1"))
                content = if (kind == 7) "+" else ""
            }

            9735 -> {
                val target = recentNote(i, rnd)
                pubkey = hex64(4, rnd.below(12))
                tags.add(arrayOf("e", id(target)))
                p(authorOf(target))
                tags.add(arrayOf("P", author(rnd.skewed(AUTHORS))))
                tags.add(arrayOf("bolt11", "lnbc" + hex64(5, i).repeat(4)))
                tags.add(arrayOf("description", "{\"kind\":9734,\"content\":\"\",\"tags\":[],\"pubkey\":\"" + author(1) + "\"}"))
            }

            1059 -> {
                pubkey = hex64(6, i)
                p(rnd.skewed(300))
                content = hex64(8, i).repeat(12)
            }

            4 -> {
                p(rnd.skewed(300))
                content = hex64(8, i).repeat(3)
            }

            3 -> {
                val n = 20 + rnd.skewed(800)
                val seen = HashSet<Int>()
                repeat(n) { seen.add(rnd.skewed(AUTHORS)) }
                seen.forEach { p(it) }
            }

            0 -> {
                content = "{\"name\":\"" + text(rnd, 2) + "\",\"about\":\"" + text(rnd, 12) + "\"}"
            }

            10002 -> {
                repeat(5) { tags.add(arrayOf("r", "wss://relay$it.example.com/")) }
            }

            30023, 30078 -> {
                tags.add(arrayOf("d", "doc" + rnd.below(6)))
                tags.add(arrayOf("title", text(rnd, 5)))
                content = text(rnd, if (kind == 30023) 400 else 20)
            }

            5 -> {
                val target = recentNote(i, rnd)
                pubkey = author(authorOf(target))
                tags.add(arrayOf("e", id(target)))
                tags.add(arrayOf("k", "1"))
            }

            1984 -> {
                p(rnd.skewed(AUTHORS))
            }

            else -> {
                p(rnd.skewed(AUTHORS))
                content = text(rnd, 20)
            }
        }
        return EventFactory.create(id(i), pubkey, time(i), kind, tags.toTypedArray(), content, SIG)
    }

    fun word(i: Int) = WORDS[i]
}

private val RELAY = RelayUrlNormalizer.normalizeOrNull("wss://stress.example.com/")

private fun open(
    db: String,
    profile: String,
): EventStore =
    EventStore(
        dbName = db,
        relay = RELAY,
        // `-Dstress.pragmas="PRAGMA mmap_size = 268435456;PRAGMA …"`: A/B a setting on one build.
        extraPragmas = System.getProperty("stress.pragmas")?.split(';')?.filter { it.isNotBlank() } ?: emptyList(),
        indexStrategy =
            when (profile) {
                "client" -> {
                    DefaultIndexingStrategy()
                }

                // geode's relayIndexingStrategy(), minus the live negentropy heap
                "relay" -> {
                    DefaultIndexingStrategy(
                        indexEventsByCreatedAtAlone = true,
                        indexEventsByPubkeyAlone = true,
                        indexTagsWithKindAndPubkey = true,
                        deferFullTextSearchIndexing = true,
                    )
                }

                else -> {
                    error("profile: client | relay")
                }
            },
    )

private fun sizes(db: String) = "db %.0f MB, wal %.0f MB".format(File(db).length() / 1e6, File("$db-wal").length() / 1e6)

private suspend fun build(
    db: String,
    events: Int,
    profile: String,
) {
    check(!File(db).exists()) { "$db exists" }
    val store = open(db, profile)
    val step = events / 10
    for (from in 0 until events step step) {
        var ns = 0L
        var stored = 0
        for (c in from until minOf(from + step, events) step 1000) {
            val chunk = List(minOf(1000, events - c)) { StressCorpus.event(c + it) }
            val t = System.nanoTime()
            stored += store.batchInsert(chunk).count { it.toString().startsWith("Accepted") }
            ns += System.nanoTime() - t
        }
        println("  ingest %8d..%8d  %6.1f us/event  stored %d  %s".format(from, from + step, ns / 1e3 / step, stored, sizes(db)))
    }
    if (store.needsFtsCatchUp) {
        val t = System.nanoTime()
        var done = false
        while (!done) done = store.ftsCatchUp(5000)
        println("  fts catch-up %.1f s".format((System.nanoTime() - t) / 1e9))
    }
    store.close()
}

private class Shape(
    val name: String,
    val count: Boolean = false,
    val filters: (StressCorpus.Rnd) -> List<Filter>,
)

private const val DAY = 86_400L

private fun shapes(total: Int): List<Shape> {
    val now = StressCorpus.time(total)

    fun follows(
        r: StressCorpus.Rnd,
        n: Int,
    ): List<String> {
        val s = LinkedHashSet<Int>()
        while (s.size < n) s.add(r.skewed(StressCorpus.AUTHORS))
        return s.map(StressCorpus::author)
    }

    fun notes(
        r: StressCorpus.Rnd,
        n: Int,
    ): List<String> {
        val s = LinkedHashSet<String>()
        var i = total - 1 - r.below(total / 2)
        while (s.size < n && i > 0) {
            if (StressCorpus.kind(i) == 1) s.add(StressCorpus.id(i))
            i--
        }
        return s.toList()
    }

    fun person(r: StressCorpus.Rnd) = listOf(StressCorpus.author(r.skewed(300)))
    val feedKinds = listOf(1, 6, 16, 20, 21, 22, 1068, 1111, 9802, 30023, 30311, 1311, 34235, 1063)
    val inbox = listOf(1, 6, 7, 16, 1111, 9735, 9802, 1984)
    val meta = listOf(0, 3, 10002, 10000, 10050)
    return listOf(
        Shape("global notes, limit 100") { listOf(Filter(kinds = listOf(1), limit = 100)) },
        Shape("global x 5 kinds, limit 100") { listOf(Filter(kinds = listOf(1, 6, 7, 1111, 30023), limit = 100)) },
        Shape("firehose, limit 500") { listOf(Filter(limit = 500)) },
        Shape("firehose, since 1h") { listOf(Filter(since = now - 3600)) },
        Shape("ids x100") { r -> listOf(Filter(ids = List(100) { StressCorpus.id(r.below(total)) })) },
        Shape("author timeline, 3 kinds, limit 50") { r -> listOf(Filter(kinds = listOf(1, 6, 30023), authors = person(r), limit = 50)) },
        Shape("author, no kinds, limit 100") { r -> listOf(Filter(authors = person(r), limit = 100)) },
        Shape("home 150 x 2 kinds, limit 100") { r -> listOf(Filter(kinds = listOf(1, 6), authors = follows(r, 150), limit = 100)) },
        Shape("home 500 x 2 kinds, limit 200") { r -> listOf(Filter(kinds = listOf(1, 6), authors = follows(r, 500), limit = 200)) },
        Shape("home 500 x 14 kinds, limit 200") { r -> listOf(Filter(kinds = feedKinds, authors = follows(r, 500), limit = 200)) },
        Shape("home 500 quiet x 2 kinds, limit 200") { r -> listOf(Filter(kinds = listOf(1, 6), authors = List(500) { StressCorpus.author(StressCorpus.AUTHORS - 1 - r.below(5000)) }.distinct(), limit = 200)) },
        Shape("home 500, no kinds, limit 200") { r -> listOf(Filter(authors = follows(r, 500), limit = 200)) },
        Shape("home 2000 x 14 kinds, limit 200") { r -> listOf(Filter(kinds = feedKinds, authors = follows(r, 2000), limit = 200)) },
        Shape("home 500 x 14 kinds, since 1h") { r -> listOf(Filter(kinds = feedKinds, authors = follows(r, 500), since = now - 3600)) },
        Shape("rare kind of 500 follows, limit 100") { r -> listOf(Filter(kinds = listOf(30311, 31922), authors = follows(r, 500), limit = 100)) },
        Shape("profiles of 500, no limit") { r -> listOf(Filter(kinds = listOf(0), authors = follows(r, 500))) },
        Shape("metadata of 500 x 5 kinds, limit 1000") { r -> listOf(Filter(kinds = meta, authors = follows(r, 500), limit = 1000)) },
        Shape("inbox #p x 8 kinds, limit 200") { r -> listOf(Filter(kinds = inbox, tags = mapOf("p" to person(r)), limit = 200)) },
        Shape("inbox #p x 1 kind, limit 200") { r -> listOf(Filter(kinds = listOf(7), tags = mapOf("p" to person(r)), limit = 200)) },
        Shape("inbox #p, no kinds, limit 200") { r -> listOf(Filter(tags = mapOf("p" to person(r)), limit = 200)) },
        Shape("gift wraps #p, since 7d") { r -> listOf(Filter(kinds = listOf(1059), tags = mapOf("p" to person(r)), since = now - 7 * DAY)) },
        Shape("dm room, limit 100") { r -> listOf(Filter(kinds = listOf(4), authors = person(r), tags = mapOf("p" to person(r)), limit = 100)) },
        Shape("thread #e, 2 kinds") { r -> listOf(Filter(kinds = listOf(1, 1111), tags = mapOf("e" to notes(r, 1)))) },
        Shape("watcher #e x100 x 5 kinds, limit 500") { r -> listOf(Filter(kinds = listOf(1, 6, 7, 1111, 9735), tags = mapOf("e" to notes(r, 100)), limit = 500)) },
        Shape("watcher #e x100 x 5 kinds, no limit") { r -> listOf(Filter(kinds = listOf(1, 6, 7, 1111, 9735), tags = mapOf("e" to notes(r, 100)))) },
        Shape("watcher #e x500 x 8 kinds, limit 500") { r -> listOf(Filter(kinds = listOf(1, 6, 7, 16, 1111, 9735, 1984, 9802), tags = mapOf("e" to notes(r, 500)), limit = 500)) },
        Shape("hashtag, limit 100") { r -> listOf(Filter(kinds = listOf(1), tags = mapOf("t" to listOf(StressCorpus.word(r.skewed(200)))), limit = 100)) },
        Shape("hashtags x20 x 3 kinds, limit 200") { r -> listOf(Filter(kinds = listOf(1, 1111, 30023), tags = mapOf("t" to List(20) { StressCorpus.word(it * 3 + r.below(3)) }), limit = 200)) },
        Shape("two tag names #p+#t, limit 100") { r -> listOf(Filter(kinds = listOf(1), tags = mapOf("p" to person(r), "t" to listOf(StressCorpus.word(r.skewed(200)))), limit = 100)) },
        Shape("follows' reports #p x200") { r -> listOf(Filter(kinds = listOf(1984), authors = follows(r, 500), tags = mapOf("p" to follows(r, 200)), limit = 500)) },
        Shape("addressable coordinate") { r -> listOf(Filter(kinds = listOf(30023), authors = person(r), tags = mapOf("d" to listOf("doc" + r.below(6))))) },
        Shape("multi: home+inbox+metadata") { r ->
            val me = person(r)
            listOf(
                Filter(kinds = feedKinds, authors = follows(r, 500), limit = 200),
                Filter(kinds = inbox, tags = mapOf("p" to me), limit = 200),
                Filter(kinds = meta, authors = me, limit = 10),
            )
        },
        Shape("multi: home x2 kinds + inbox x1") { r ->
            listOf(
                Filter(kinds = listOf(1, 6), authors = follows(r, 150), limit = 100),
                Filter(kinds = listOf(7), tags = mapOf("p" to person(r)), limit = 100),
            )
        },
        Shape("multi: 40 one-note reply filters") { r -> notes(r, 40).map { Filter(kinds = listOf(1, 7), tags = mapOf("e" to listOf(it)), limit = 50) } },
        Shape("search common word, limit 50") { r -> listOf(Filter(search = StressCorpus.word(r.below(10)), limit = 50)) },
        Shape("search rare word, limit 50") { r -> listOf(Filter(search = StressCorpus.word(2000 + r.below(2000)), limit = 50)) },
        Shape("search two words, kind 1, limit 50") { r -> listOf(Filter(kinds = listOf(1), search = StressCorpus.word(r.below(30)) + " " + StressCorpus.word(r.below(30)), limit = 50)) },
        Shape("count reactions of a note", count = true) { r -> listOf(Filter(kinds = listOf(7), tags = mapOf("e" to notes(r, 1)))) },
        Shape("count of the hottest tag", count = true) { listOf(Filter(kinds = listOf(7), tags = mapOf("k" to listOf("1")))) },
        Shape("count followers #p kind 3", count = true) { r -> listOf(Filter(kinds = listOf(3), tags = mapOf("p" to person(r)))) },
        Shape("count inbox #p x 8 kinds", count = true) { r -> listOf(Filter(kinds = inbox, tags = mapOf("p" to person(r)))) },
        Shape("count notes of 500 follows", count = true) { r -> listOf(Filter(kinds = listOf(1), authors = follows(r, 500))) },
        Shape("count all kind 1", count = true) { listOf(Filter(kinds = listOf(1))) },
    )
}

/** Runs [shape] and folds what it returned into a digest that ignores the order of same-second rows. */
private suspend fun runShape(
    store: EventStore,
    shape: Shape,
    filters: List<Filter>,
): Pair<Int, Long> {
    if (shape.count) return store.count(filters).let { it to it.toLong() }
    var rows = 0
    var digest = 0L
    store.rawQuery(filters) {
        rows++
        digest += StressCorpus.mix(it.createdAt)
    }
    return rows to digest
}

private fun List<Long>.pct(p: Double) = this[minOf(size - 1, (size * p).toInt())] / 1e6

private suspend fun query(
    db: String,
    profile: String,
    rounds: Int,
    only: String?,
) {
    val store = open(db, profile)
    val total = store.rawTotal()
    // What a relay's periodic `optimize()` leaves behind: plans must hold with statistics too.
    if (System.getProperty("stress.analyze") != null) store.store.analyse()
    println("  %-42s %9s %9s %9s %8s  %s".format("query (ms)", "p50", "p95", "max", "rows", "digest"))
    for (shape in shapes(total)) {
        if (only != null && only !in shape.name) continue
        val rnd = StressCorpus.Rnd(42)
        repeat(3) { runShape(store, shape, shape.filters(rnd)) }
        val ns = ArrayList<Long>()
        var rows = 0
        var digest = 0L
        repeat(rounds) {
            val filters = shape.filters(rnd)
            val t = System.nanoTime()
            val (n, d) = runShape(store, shape, filters)
            ns.add(System.nanoTime() - t)
            rows += n
            digest = digest * 31 + d
        }
        ns.sort()
        println("  %-42s %9.2f %9.2f %9.2f %8d  %016x".format(shape.name, ns.pct(0.5), ns.pct(0.95), ns.last() / 1e6, rows / rounds, digest))
    }
    store.close()
}

/** How many corpus events the file was built from: its newest ones are stored in order. */
private suspend fun EventStore.rawTotal(): Int {
    var newest = 0L
    rawQuery(listOf(Filter(kinds = listOf(7), limit = 1))) { newest = it.createdAt }
    return ((newest - StressCorpus.BASE) / 3).toInt()
}

private inline fun phase(
    name: String,
    ops: Int,
    body: () -> Unit,
) {
    val t = System.nanoTime()
    body()
    val ns = System.nanoTime() - t
    println("  %-42s %9.1f us/op  (%d ops, %.2f s)".format(name, ns / 1e3 / ops, ops, ns / 1e9))
}

private suspend fun write(
    db: String,
    profile: String,
) {
    val store = open(db, profile)
    val total = store.rawTotal() + 100
    var next = total

    fun fresh(n: Int) = List(n) { StressCorpus.event(next++) }
    val now = StressCorpus.time(total)
    val sig = "0".repeat(128)
    store.batchInsert(fresh(5000))
    val batch = fresh(20_000).chunked(100)
    phase("batch insert x100", 20_000) { batch.forEach { store.batchInsert(it) } }
    phase("duplicate batch x100", 20_000) { batch.forEach { store.batchInsert(it) } }
    val singles = fresh(2000)
    phase("single insert", 2000) { singles.forEach { val _ = runCatching { store.insert(it) } } }

    val lists =
        List(300) { v ->
            val r = StressCorpus.Rnd(v * 99L)
            EventFactory.create<Event>(StressCorpus.hex64(20, v), StressCorpus.author(5), now + 300_000 + v, 3, Array(1000) { arrayOf("p", StressCorpus.author(r.below(StressCorpus.AUTHORS))) }, "", sig)
        }
    phase("replace a 1000-p kind 3", 300) { lists.forEach { store.insert(it) } }
    val stale = List(300) { v -> EventFactory.create<Event>(StressCorpus.hex64(21, v), StressCorpus.author(5), now + 200_000 + v, 3, emptyArray(), "", sig) }
    phase("stale kind 3 rejected", 300) { store.batchInsert(stale) }

    val own = (total - 50_000 until total).filter { StressCorpus.kind(it) == 1 }.take(2000)
    val deletions =
        own.mapIndexed { v, i ->
            EventFactory.create<Event>(StressCorpus.hex64(22, v), StressCorpus.author(StressCorpus.authorOf(i)), now, 5, arrayOf(arrayOf("e", StressCorpus.id(i))), "", sig)
        }
    phase("kind 5 of one note, single", 2000) { deletions.forEach { store.insert(it) } }

    val expiring = List(5000) { v -> EventFactory.create<Event>(StressCorpus.hex64(23, v), StressCorpus.author(v), now, 1, arrayOf(arrayOf("expiration", (System.currentTimeMillis() / 1000 + (if (v % 2 == 0) 3 else 9_999_999)).toString())), "", sig) }
    store.batchInsert(expiring)
    phase("expiration sweep, nothing due", 1) { store.deleteExpiredEvents() }
    Thread.sleep(4500)
    phase("expiration sweep, 2500 due", 1) { store.deleteExpiredEvents() }

    val vanish = EventFactory.create<Event>(StressCorpus.hex64(24, 1), StressCorpus.author(0), now + 1000, 62, arrayOf(arrayOf("relay", "ALL_RELAYS")), "", sig)
    println("  vanish removes " + store.count(Filter(authors = listOf(StressCorpus.author(0)))))
    phase("vanish of the most prolific author", 1) { store.insert(vanish) }
    phase("negentropy ids, all", 1) { println("  snapshot " + store.snapshotIdsForNegentropy(listOf(Filter())).size) }
    phase("negentropy ids, kinds 1,6,7", 1) { println("  snapshot " + store.snapshotIdsForNegentropy(listOf(Filter(kinds = listOf(1, 6, 7)))).size) }
    println("  " + sizes(db))
    store.close()
}

private suspend fun mixed(
    db: String,
    profile: String,
    seconds: Int,
) = coroutineScope {
    val store = open(db, profile)
    val total = store.rawTotal() + 40_000
    val shapes = shapes(total - 40_000).filter { !it.name.startsWith("search") && "2000" !in it.name && "all kind" !in it.name }
    val end = System.nanoTime() + seconds * 1_000_000_000L
    val reads = ConcurrentLinkedQueue<Long>()
    val failures = ConcurrentLinkedQueue<Throwable>()
    val readers =
        List(8) { w ->
            async(Dispatchers.IO) {
                val r = StressCorpus.Rnd(1000L + w)
                while (System.nanoTime() < end) {
                    val s = shapes[r.below(shapes.size)]
                    val f = s.filters(r)
                    val t = System.nanoTime()
                    val _ = runCatching { runShape(store, s, f) }.onFailure { failures.add(it) }
                    reads.add(System.nanoTime() - t)
                }
            }
        }
    val writes = ArrayList<Long>()
    var written = 0
    var maxWal = 0L
    val writer =
        async(Dispatchers.IO) {
            var next = total
            while (System.nanoTime() < end) {
                val b = List(64) { StressCorpus.event(next++) }
                val t = System.nanoTime()
                store.batchInsert(b)
                writes.add(System.nanoTime() - t)
                written += b.size
                maxWal = maxOf(maxWal, File("$db-wal").length())
            }
        }
    readers.awaitAll()
    writer.await()
    val rs = reads.sorted()
    writes.sort()
    println("  reads  %7.0f/s  p50 %.2f  p95 %.2f  p99 %.2f  max %.2f ms".format(rs.size.toDouble() / seconds, rs.pct(0.5), rs.pct(0.95), rs.pct(0.99), rs.last() / 1e6))
    println("  writes %7.0f ev/s  batch p50 %.2f  p95 %.2f  p99 %.2f  max %.2f ms  max wal %.0f MB".format(written.toDouble() / seconds, writes.pct(0.5), writes.pct(0.95), writes.pct(0.99), writes.last() / 1e6, maxWal / 1e6))
    println("  failures ${failures.size} ${failures.firstOrNull() ?: ""}")
    store.close()
}

fun main(args: Array<String>) =
    runBlocking {
        println("== ${args.joinToString(" ")}")
        when (args[0]) {
            "build" -> build(args[1], args[2].toInt(), args[3])
            "query" -> query(args[1], args[2], args.getOrNull(3)?.toInt() ?: 40, args.getOrNull(4))
            "write" -> write(args[1], args[2])
            "mixed" -> mixed(args[1], args[2], args.getOrNull(3)?.toInt() ?: 20)
            else -> error("build | query | write | mixed")
        }
    }
