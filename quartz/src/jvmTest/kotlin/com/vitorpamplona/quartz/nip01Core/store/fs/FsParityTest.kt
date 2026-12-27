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
package com.vitorpamplona.quartz.nip01Core.store.fs

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.conformance.ConformanceCorpus
import com.vitorpamplona.quartz.nip01Core.store.conformance.StoreConformance
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Parity matrix: drive both [EventStore] (SQLite) and [FsEventStore]
 * with identical event streams and assert their `query()` results
 * agree. This is the strongest end-to-end check that the file-backed
 * store implements the same semantics as the SQLite reference.
 *
 * SQLite throws on blocked inserts (NIP-09 tombstones, NIP-62 vanish);
 * the FS store silently skips. Both observable outcomes are "event not
 * persisted", so the parity helper catches insert exceptions on the
 * SQLite side and proceeds — what matters is the post-insert state.
 */
class FsParityTest {
    private val signer = NostrSignerSync()
    private val otherSigner = NostrSignerSync()

    private lateinit var fsRoot: Path
    private lateinit var fs: FsEventStore
    private lateinit var sqlite: EventStore

    @BeforeTest
    fun setup() {
        fsRoot = Files.createTempDirectory("fs-parity-")
        fs = FsEventStore(fsRoot)
        // Pass dbName=null so SQLite uses an in-memory database.
        sqlite = EventStore(dbName = null)
    }

    @AfterTest
    fun tearDown() {
        try {
            fs.close()
        } catch (_: Throwable) {
        }
        try {
            sqlite.close()
        } catch (_: Throwable) {
        }
        if (fsRoot.exists()) {
            Files.walk(fsRoot).use { it.sorted(Comparator.reverseOrder()).forEach { p -> Files.deleteIfExists(p) } }
        }
    }

    /** Insert into both stores. Swallow SQLite rejections (we only care about the resulting state). */
    private suspend fun insertBoth(event: Event) {
        try {
            sqlite.insert(event)
        } catch (_: Throwable) {
        }
        try {
            fs.insert(event)
        } catch (_: Throwable) {
        }
    }

    /** Assert both stores return the same ids (as a set) for the given filter. */
    private suspend fun assertParity(
        filter: Filter,
        message: String = "",
    ) {
        val sqliteIds = sqlite.query<Event>(filter).map { it.id }.toSet()
        val fsIds = fs.query<Event>(filter).map { it.id }.toSet()
        assertEquals(sqliteIds, fsIds, "parity mismatch: $message")
    }

    /** Same, but expect a stable DESC-by-createdAt ordering. */
    private suspend fun assertParityOrdered(
        filter: Filter,
        message: String = "",
    ) {
        val sqliteIds = sqlite.query<Event>(filter).map { it.id }
        val fsIds = fs.query<Event>(filter).map { it.id }
        assertEquals(sqliteIds, fsIds, "ordered parity mismatch: $message")
    }

    private suspend fun assertParityOrdered(
        filters: List<Filter>,
        message: String = "",
    ) {
        val sqliteIds = sqlite.query<Event>(filters).map { it.id }
        val fsIds = fs.query<Event>(filters).map { it.id }
        assertEquals(sqliteIds, fsIds, "ordered parity mismatch: $message")
    }

    private fun note(
        body: String,
        ts: Long,
        s: NostrSignerSync = signer,
    ): TextNoteEvent = s.sign(TextNoteEvent.build(body, createdAt = ts))

    private fun article(
        slug: String,
        body: String,
        ts: Long,
    ): LongFormContentEvent =
        signer.sign(
            createdAt = ts,
            kind = LongFormContentEvent.KIND,
            tags = arrayOf(arrayOf("d", slug)),
            content = body,
        )

    // ------------------------------------------------------------------
    // Basic insert / query
    // ------------------------------------------------------------------

    @Test
    fun `id lookup matches`() =
        runBlocking {
            val n = note("hello", 10)
            insertBoth(n)
            assertParity(Filter(ids = listOf(n.id)))
        }

    @Test
    fun `kind + author query matches`() =
        runBlocking {
            val a = note("a", 1)
            val b = note("b", 2)
            val c = note("c", 3, s = otherSigner)
            listOf(a, b, c).forEach { insertBoth(it) }

            assertParityOrdered(Filter(kinds = listOf(1), authors = listOf(signer.pubKey)))
            assertParityOrdered(Filter(authors = listOf(signer.pubKey, otherSigner.pubKey)))
        }

    @Test
    fun `since until limit match`() =
        runBlocking {
            repeat(10) { i -> insertBoth(note("n$i", i.toLong() + 1)) }
            assertParityOrdered(Filter(authors = listOf(signer.pubKey), since = 4, until = 8))
            assertParityOrdered(Filter(authors = listOf(signer.pubKey), limit = 3))
        }

    // ------------------------------------------------------------------
    // Tag indexing
    // ------------------------------------------------------------------

    @Test
    fun `single-letter tag queries match`() =
        runBlocking {
            val tagged =
                signer.sign<Event>(
                    createdAt = 5,
                    kind = 1,
                    tags = arrayOf(arrayOf("t", "nostr"), arrayOf("t", "bitcoin")),
                    content = "x",
                )
            val plain = note("plain", 6)
            insertBoth(tagged)
            insertBoth(plain)

            assertParity(Filter(tags = mapOf("t" to listOf("nostr"))))
            assertParity(Filter(tags = mapOf("t" to listOf("nostr", "bitcoin"))))
        }

    // ------------------------------------------------------------------
    // Replaceable / Addressable
    // ------------------------------------------------------------------

    @Test
    fun `replaceable newer wins parity`() =
        runBlocking {
            val v1 =
                signer.sign<Event>(
                    createdAt = 100,
                    kind = 0,
                    tags = emptyArray(),
                    content = "{\"name\":\"v1\"}",
                )
            val v2 =
                signer.sign<Event>(
                    createdAt = 200,
                    kind = 0,
                    tags = emptyArray(),
                    content = "{\"name\":\"v2\"}",
                )
            insertBoth(v1)
            insertBoth(v2)

            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(0)))
            assertParity(Filter(ids = listOf(v1.id)))
        }

    @Test
    fun `replaceable older rejected parity`() =
        runBlocking {
            val newer =
                signer.sign<Event>(createdAt = 200, kind = 0, tags = emptyArray(), content = "{\"name\":\"new\"}")
            val older =
                signer.sign<Event>(createdAt = 100, kind = 0, tags = emptyArray(), content = "{\"name\":\"old\"}")
            insertBoth(newer)
            insertBoth(older)

            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(0)))
        }

    @Test
    fun `addressable d-tag dedup parity`() =
        runBlocking {
            val v1 = article("intro", "v1", 10)
            val v2 = article("intro", "v2", 20)
            val v3 = article("about", "bio", 15)
            insertBoth(v1)
            insertBoth(v2)
            insertBoth(v3)

            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(LongFormContentEvent.KIND)))
        }

    @Test
    fun `replaceable same-createdAt lexical id tiebreaker parity`() =
        runBlocking {
            // Two kind-0 events with identical createdAt produce different ids
            // because their content differs. NIP-01 says the lexically smaller
            // id wins on a tie. Both stores must agree, regardless of insertion
            // order.
            val a =
                signer.sign<Event>(
                    createdAt = 100,
                    kind = 0,
                    tags = emptyArray(),
                    content = "{\"name\":\"a\"}",
                )
            val b =
                signer.sign<Event>(
                    createdAt = 100,
                    kind = 0,
                    tags = emptyArray(),
                    content = "{\"name\":\"b\"}",
                )

            insertBoth(a)
            insertBoth(b)

            assertParity(
                Filter(authors = listOf(signer.pubKey), kinds = listOf(0)),
                "loser-then-winner: lexically smaller id should win",
            )
            assertParity(
                Filter(ids = listOf(a.id, b.id)),
                "the loser must not survive in the by-id query",
            )
        }

    @Test
    fun `addressable same-createdAt lexical id tiebreaker parity`() =
        runBlocking {
            val a = article("tie", "version a", 100)
            val b = article("tie", "version b", 100)

            insertBoth(a)
            insertBoth(b)

            assertParity(
                Filter(
                    authors = listOf(signer.pubKey),
                    kinds = listOf(LongFormContentEvent.KIND),
                    tags = mapOf("d" to listOf("tie")),
                ),
            )
            assertParity(Filter(ids = listOf(a.id, b.id)))
        }

    // ------------------------------------------------------------------
    // Deletion (NIP-09)
    // ------------------------------------------------------------------

    @Test
    fun `deletion by id parity`() =
        runBlocking {
            val a = note("a", 10)
            val b = note("b", 20)
            insertBoth(a)
            insertBoth(b)

            val del = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(a), createdAt = 30))
            insertBoth(del)

            assertParity(Filter(ids = listOf(a.id)))
            assertParity(Filter(ids = listOf(b.id)))
            assertParity(Filter(kinds = listOf(DeletionRequestEvent.KIND)))

            // Re-insert blocked.
            insertBoth(a)
            assertParity(Filter(ids = listOf(a.id)))
        }

    @Test
    fun `deletion by address parity`() =
        runBlocking {
            val v = article("intro", "v1", 10)
            insertBoth(v)

            val del = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(v), createdAt = 20))
            insertBoth(del)

            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(LongFormContentEvent.KIND)))

            // Older event at this address must be blocked, newer must pass.
            insertBoth(article("intro", "older", 5))
            insertBoth(article("intro", "newer", 100))

            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(LongFormContentEvent.KIND)))
        }

    // ------------------------------------------------------------------
    // Expiration (NIP-40)
    // ------------------------------------------------------------------

    @Test
    fun `a kind with no class is replaced and deleted parity (STORE-W02)`() =
        runBlocking {
            fun unknown(
                id: Int,
                createdAt: Long,
                kind: Int,
                vararg tags: Array<String>,
            ) = EventFactory.create<Event>(id.toString(16).padStart(64, '0'), "a".repeat(64), createdAt, kind, arrayOf(*tags), "", "0".repeat(128))

            val newest = unknown(3, 20, 39_997, arrayOf("d", "x"))
            listOf(
                unknown(1, 10, 39_997, arrayOf("d", "x")),
                newest,
                unknown(4, 15, 39_997, arrayOf("d", "x")),
                unknown(5, 15, 39_997, arrayOf("d", "y")),
                unknown(6, 15, 10_500),
                unknown(7, 16, 10_002),
            ).forEach { insertBoth(it) }
            assertParity(Filter(kinds = listOf(39_997)))
            assertEquals(2, sqlite.count(Filter(kinds = listOf(39_997))))
            // The last one is no replaceable's address: it deletes nothing.
            insertBoth(unknown(8, 30, 5, arrayOf("a", "39997:${"a".repeat(64)}:x"), arrayOf("a", "10500:${"a".repeat(64)}:"), arrayOf("a", "10002:${"a".repeat(64)}:z")))
            insertBoth(newest)
            assertParity(Filter(kinds = listOf(39_997, 10_500, 10_002)))
            assertEquals(2, sqlite.count(Filter(kinds = listOf(39_997, 10_500, 10_002))))
        }

    /** Stores written before the rule have such events without a slot, every version of them. */
    @Test
    fun `opening an old store gives a kind with no class its addresses (STORE-W02)`() =
        runBlocking {
            fun unknown(
                ts: Long,
                d: String,
            ) = signer.sign<Event>(ts, 39_997, arrayOf(arrayOf("d", d)), "v$ts")

            fun forgetSlots() {
                Files.walk(fsRoot.resolve("addressable")).use { files -> files.filter { Files.isRegularFile(it) }.forEach { Files.delete(it) } }
                Files.deleteIfExists(fsRoot.resolve(".slots-by-kind"))
            }

            val versions = listOf(unknown(10, "x"), unknown(30, "x"), unknown(20, "x"), unknown(15, "y"))
            versions.forEach {
                fs.insert(it)
                forgetSlots()
            }
            val all = Filter(kinds = listOf(39_997))
            assertEquals(4, Files.list(fsRoot.resolve("idx/kind/39997")).use { it.count() })
            fs.close()

            fs = FsEventStore(fsRoot)
            assertEquals(listOf(versions[1].id, versions[3].id), fs.query<Event>(all).map { it.id })
            fs.insert(versions[2])
            assertEquals(2, fs.count(all))
            fs.insert(signer.sign<Event>(40, 5, arrayOf(arrayOf("a", "39997:${signer.pubKey}:x")), ""))
            assertEquals(listOf(versions[3].id), fs.query<Event>(all).map { it.id })
        }

    @Test
    fun `search expression parity (STORE-S04)`() =
        runBlocking {
            listOf("alpha beta", "alpha gamma", "beta gamma", "alphabet soup", "delta", "it's gm").forEachIndexed { i, text -> insertBoth(note(text, 100L + i)) }
            for (s in listOf("alpha", "alpha -beta", "alpha OR delta", "alph*", "(alpha OR beta) NOT gamma", "gamma -(alpha OR soup)", "-alpha", "alpha !", "it's", "!", "\"alpha beta\"", "alpha AND (beta OR gamma)", "alp* -beta -gamma")) {
                assertParityOrdered(Filter(search = s), s)
            }
            assertEquals(3, fs.count(Filter(search = "alph*")))
        }

    @Test
    fun `expiration sweep parity`() =
        runBlocking {
            // Build events with future-then-past expirations relative to now.
            val now = TimeUtils.now()
            val expired =
                signer.sign<Event>(
                    createdAt = now - 100,
                    kind = 1,
                    tags = arrayOf(arrayOf("expiration", (now - 50).toString())),
                    content = "old",
                )
            val alive =
                signer.sign<Event>(
                    createdAt = now - 100,
                    kind = 1,
                    tags = arrayOf(arrayOf("expiration", (now + 1_000_000).toString())),
                    content = "still here",
                )
            insertBoth(expired) // both stores reject (already expired)
            insertBoth(alive)

            assertParity(Filter(ids = listOf(expired.id)))
            assertParity(Filter(ids = listOf(alive.id)))

            // Sweep both; alive survives.
            sqlite.deleteExpiredEvents()
            fs.deleteExpiredEvents()
            assertParity(Filter(ids = listOf(alive.id)))
        }

    // ------------------------------------------------------------------
    // Search (NIP-50)
    // ------------------------------------------------------------------

    @Test
    fun `search parity`() =
        runBlocking {
            val a = note("hello bitcoin", 1)
            val b = note("nostr only", 2)
            val c = note("bitcoin and nostr", 3)
            insertBoth(a)
            insertBoth(b)
            insertBoth(c)

            // Tokenizers differ slightly between SQLite FTS5 unicode61 and
            // our Kotlin port, so we stick to plain ASCII single-token queries
            // where both should agree.
            assertParity(Filter(search = "bitcoin"))
            assertParity(Filter(search = "nostr"))
        }

    // ------------------------------------------------------------------
    // Count
    // ------------------------------------------------------------------

    @Test
    fun `count parity across mixed stream`() =
        runBlocking {
            listOf(
                note("a", 1),
                note("b", 2),
                note("c", 3),
                note("from-other", 4, s = otherSigner),
            ).forEach { insertBoth(it) }

            val filter = Filter(authors = listOf(signer.pubKey))
            assertEquals(sqlite.count(filter), fs.count(filter))
        }

    // ------------------------------------------------------------------
    // Mixed kitchen-sink scenario
    // ------------------------------------------------------------------

    @Test
    fun `kitchen sink scenario`() =
        runBlocking {
            // Notes
            val n1 = note("first", 1)
            val n2 = note("second", 2)
            // Replaceable
            val meta1 =
                signer.sign<Event>(createdAt = 10, kind = 0, tags = emptyArray(), content = "{\"name\":\"v1\"}")
            val meta2 =
                signer.sign<Event>(createdAt = 20, kind = 0, tags = emptyArray(), content = "{\"name\":\"v2\"}")
            // Addressable
            val artA = article("a", "A v1", 30)
            val artB = article("b", "B v1", 30)
            val artBv2 = article("b", "B v2", 50)
            // Deletion of n1
            val del = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(n1), createdAt = 40))

            listOf(n1, n2, meta1, meta2, artA, artB, artBv2, del).forEach { insertBoth(it) }

            // Snapshots that should match.
            assertParity(Filter(ids = listOf(n1.id)), "n1 deleted")
            assertParity(Filter(ids = listOf(n2.id)), "n2 alive")
            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(0)), "metadata winner")
            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(LongFormContentEvent.KIND)), "articles set")
            assertParity(Filter(authors = listOf(signer.pubKey), kinds = listOf(DeletionRequestEvent.KIND)), "deletion present")
        }

    @Test
    fun `the store conformance battery finds no divergence`() =
        runBlocking {
            // The battery any external store runs against the SQLite reference: sets, order and
            // counts over a seeded corpus that exercises supersession, deletions and re-offers.
            val corpus = ConformanceCorpus.generate(ConformanceCorpus.Config(size = 1_000))
            StoreConformance.load(sqlite, corpus)
            StoreConformance.load(fs, corpus)

            val report = StoreConformance.compare(sqlite, fs, StoreConformance.battery(corpus))
            assertTrue(report.ok, report.summary())
        }

    @Test
    fun `deletion of a deletion has no effect in either store (STORE-D05)`() =
        runBlocking {
            val n1 = note("deleted", 10)
            val n2 = note("also deleted", 11)
            val first = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(n1), createdAt = 30))
            val second = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(first), createdAt = 40))
            // The other arrival order: the deletion of the deletion lands first.
            val third = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(n2), createdAt = 50))
            val fourth = signer.sign<DeletionRequestEvent>(DeletionRequestEvent.build(listOf(third), createdAt = 60))

            listOf(n1, first, second, fourth, n2, third, n1).forEach { insertBoth(it) }

            val kind5s = Filter(authors = listOf(signer.pubKey), kinds = listOf(DeletionRequestEvent.KIND))
            assertParity(kind5s, "every deletion stays")
            assertEquals(4, fs.query<Event>(kind5s).size)
            assertParity(Filter(ids = listOf(n1.id, n2.id)), "targets stay deleted")
            assertEquals(0, fs.query<Event>(Filter(ids = listOf(n1.id, n2.id))).size)
        }

    // ------------------------------------------------------------------
    // Multi-filter union
    // ------------------------------------------------------------------

    @Test
    fun `multi-filter union is one newest-first order (STORE-F07)`() =
        runBlocking {
            // The second filter's events are the newer ones: concatenating per filter put them last.
            listOf(note("a1", 1), note("a2", 3), note("b1", 2, s = otherSigner), note("b2", 4, s = otherSigner)).forEach { insertBoth(it) }
            val filters = listOf(Filter(authors = listOf(signer.pubKey)), Filter(authors = listOf(otherSigner.pubKey)))

            assertParityOrdered(filters)
            assertEquals(listOf(4L, 3L, 2L, 1L), fs.query<Event>(filters).map { it.createdAt })
            val streamed = mutableListOf<Long>()
            fs.query<Event>(filters) { streamed += it.createdAt }
            assertEquals(listOf(4L, 3L, 2L, 1L), streamed)
        }

    // ------------------------------------------------------------------
    // Direct delete by filter
    // ------------------------------------------------------------------

    @Test
    fun `delete by filter parity`() =
        runBlocking {
            val toKill = note("dead", 5)
            val survivor = note("alive", 6)
            insertBoth(toKill)
            insertBoth(survivor)

            sqlite.delete(Filter(ids = listOf(toKill.id)))
            fs.delete(Filter(ids = listOf(toKill.id)))

            assertParity(Filter(authors = listOf(signer.pubKey)))
        }
}
