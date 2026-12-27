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
package com.vitorpamplona.quartz.nip01Core.relay.client.stress

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.filters.FilterIndex
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.store.sqlite.DefaultIndexingStrategy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.testing.SyntheticEvents
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Random input for what a client reads and writes; the seeds are fixed, so a failure repeats. */
class WireFuzzStressTest {
    @Before
    fun quiet() {
        Log.minLevel = LogLevel.ERROR
    }

    @After
    fun loud() {
        Log.minLevel = LogLevel.DEBUG
    }

    private val alphabet =
        listOf("a", "Z", "0", "\"", "\\", "/", "\n", "\r", "\t", "\b", "\u000C", "\u0000", "\u001F", "\u007F", "\u2028", "é", "中", "😀", "{", "}", "[", "]", ",", ":", "id", "sig", "\\u0041", " ")

    private fun Random.text(max: Int = 12) = buildString { repeat(nextInt(max)) { append(alphabet.random(this@text)) } }

    private fun Random.hex(chars: Int) = buildString { repeat(chars) { append("0123456789abcdef".random(this@hex)) } }

    private fun Random.event() =
        Event(
            hex(64),
            hex(64),
            nextLong(0, 2_000_000_000),
            nextInt(0, 65_536),
            Array(nextInt(5)) { Array(1 + nextInt(4)) { text() } },
            text(60),
            hex(128),
        )

    private fun assertSame(
        expected: Event,
        actual: Event,
    ) {
        assertEquals(expected.id, actual.id)
        assertEquals(expected.pubKey, actual.pubKey)
        assertEquals(expected.createdAt, actual.createdAt)
        assertEquals(expected.kind, actual.kind)
        assertEquals(expected.content, actual.content)
        assertEquals(expected.sig, actual.sig)
        assertEquals(expected.tags.map { it.toList() }, actual.tags.map { it.toList() })
    }

    @Test
    fun anyEventSurvivesTheWire() {
        val rnd = Random(1)
        val caching = CachingEventDecoder()
        repeat(30_000) {
            val event = rnd.event()
            val json = event.toJson()
            assertSame(event, Event.fromJson(json))
            val sub = rnd.text(6)
            val frame = OptimizedJsonMapper.toJson(EventMessage(sub, event))
            repeat(2) {
                val message = caching.decode(frame) as EventMessage
                assertEquals(sub, message.subId)
                assertSame(event, message.event)
            }
        }
    }

    /** A relay may send anything. A frame is read or refused with an exception, and never hangs or overflows the stack. */
    @Test
    fun brokenFramesAreRefusedNotFatal() {
        val rnd = Random(2)
        val caching = CachingEventDecoder()
        val seeds =
            listOf(
                """["EOSE","s"]""",
                """["OK","${"a".repeat(64)}",true,"duplicate: x"]""",
                """["CLOSED","s","rate-limited: slow down"]""",
                """["NOTICE","n"]""",
                """["AUTH","challenge"]""",
                """["COUNT","s",{"count":5,"approximate":true}]""",
                """["NEG-MSG","s","6100"]""",
            )
        repeat(200_000) {
            val frame =
                StringBuilder(
                    if (rnd.nextInt(3) == 0) seeds.random(rnd) else OptimizedJsonMapper.toJson(EventMessage("s", rnd.event())),
                )
            repeat(1 + rnd.nextInt(4)) {
                if (frame.isEmpty()) return@repeat
                val at = rnd.nextInt(frame.length)
                when (rnd.nextInt(4)) {
                    0 -> frame.deleteAt(at)
                    1 -> frame.insert(at, alphabet.random(rnd))
                    2 -> frame.setLength(at)
                    else -> frame.setCharAt(at, alphabet.random(rnd)[0])
                }
            }
            val text = frame.toString()
            // A copy the cache answers is the same event a full parse gives.
            val full = outcome(text) { OptimizedJsonMapper.fromJsonToMessage(text) }
            val cached = outcome(text) { caching.decode(text) }
            if (full is EventMessage && cached is EventMessage) assertSame(full.event, cached.event)
        }
        val deep = "[\"EVENT\",\"s\"," + "[".repeat(200_000)
        outcome(deep) { OptimizedJsonMapper.fromJsonToMessage(deep) }
        val deepField = "[\"EVENT\",\"s\",{\"x\":" + "{\"x\":[".repeat(200_000)
        outcome(deepField) { OptimizedJsonMapper.fromJsonToMessage(deepField) }
    }

    private inline fun <T> outcome(
        text: String,
        read: () -> T,
    ): T? =
        try {
            read()
        } catch (e: Exception) {
            null
        } catch (e: Error) {
            throw AssertionError("${e::class.simpleName} on ${text.take(300)}", e)
        }

    @Test
    fun aNormalizedUrlNormalizesToItself() {
        val rnd = Random(3)
        val parts =
            listOf("wss://", "ws://", "https://", "http://", "WSS://", "//", "relay", "Relay.COM", ".com", ".", "..", "/", "//", ":", ":443", ":80", ":3020", ":65535", ":99999", "%20", "%2F", "%", "%zz", "?", "a=b&c", "#x", "@", "user:pw@", "[", "]", "[::1]", "[2001:DB8:0:0::1]", "127.0.0.1", "é", "中", "\u200B", " ", "-", "_", "~", "'", ",", ";", ".onion", "localhost", "inbox/", "./", "../", "\"")
        repeat(300_000) {
            val url = buildString { repeat(1 + rnd.nextInt(6)) { append(parts.random(rnd)) } }
            if (it % 5_000 == 0) RelayUrlNormalizer.clearCaches()
            val first = RelayUrlNormalizer.normalizeOrNull(url) ?: return@repeat
            RelayUrlNormalizer.clearCaches()
            assertEquals(first.url, RelayUrlNormalizer.normalizeOrNull(first.url)?.url, "from ${url.map { c -> c.code.toString(16) }} $url")
        }
    }

    @Test
    fun aTrailingEncodedSpaceDoesNotEatThePort() {
        assertEquals("wss://relay.test:3020/", RelayUrlNormalizer.normalizeOrNull("wss://relay.test:3020%20")?.url)
        assertEquals("wss://relay.test:3000/", RelayUrlNormalizer.normalizeOrNull("wss://relay.test:3000%20%20")?.url)
        assertEquals("wss://relay.test/v2", RelayUrlNormalizer.normalizeOrNull("wss://relay.test/v2%20")?.url)
    }

    private val people = List(4) { SyntheticEvents.hexId(it + 1) }
    private val words = listOf("a", "b", "c", "A", "", "ä")

    private fun Random.tagValue(name: String) = if (name == "p" || name == "e") people.random(this) else words.random(this)

    private fun Random.smallEvent(seed: Int) =
        SyntheticEvents.fakeEvent(
            idSeed = seed,
            kind = listOf(1, 7, 1111).random(this),
            pubKey = people.random(this),
            createdAt = nextLong(1, 30),
            tags = Array(nextInt(4)) { listOf("t", "p", "e", "title").random(this).let { arrayOf(it, tagValue(it)) } },
        )

    private fun <T> Random.maybe(value: () -> T): T? = if (nextInt(3) == 0) value() else null

    private fun <T> Random.some(from: List<T>) = List(1 + nextInt(3)) { from.random(this) }

    private fun Random.filter(ids: Int) =
        Filter(
            ids = maybe { List(1 + nextInt(5)) { SyntheticEvents.hexId(1 + nextInt(ids)) } },
            authors = maybe { some(people) },
            kinds = maybe { some(listOf(1, 7, 1111, 9)) },
            tags = maybe { some(listOf("t", "p", "e")).distinct().associateWith { name -> List(1 + nextInt(3)) { tagValue(name) } } },
            tagsAll = maybe { mapOf("t" to some(words).distinct()) },
            since = maybe { nextLong(0, 30) },
            until = maybe { nextLong(0, 30) },
            limit = maybe { nextInt(1, 20) },
        )

    /** An empty port after an IPv6 host was read as part of the host, without its closing bracket. */
    @Test
    fun anIpv6HostKeepsItsBracket() {
        listOf("[2001:db8::1]:", "wss://[2001:db8::1]:", "wss://[2001:db8::1").forEach {
            assertEquals(null, RelayUrlNormalizer.normalizeOrNull(it)?.url, it)
        }
        assertEquals("wss://[2001:db8::1]:7777/", RelayUrlNormalizer.normalizeOrNull("[2001:db8::1]:7777")?.url)
        assertEquals("wss://[2001:db8::1]/x", RelayUrlNormalizer.normalizeOrNull("wss://[2001:db8::1]/x")?.url)
        assertEquals("wss://[2001:db8::1]/x", RelayUrlNormalizer.normalizeOrNull("wss://[2001:db8::1]:/x")?.url)
    }

    /**
     * The matcher, the index a relay routes by, and the store's SQL must agree on every filter. A
     * limit that cuts a second in two keeps the lowest ids, except on a tag query, whose index has
     * no id: there any of that second's events will do.
     */
    @Test
    fun matcherIndexAndStoreAgree() =
        runBlocking {
            val rnd = Random(4)
            val store = EventStore(null, indexStrategy = DefaultIndexingStrategy(useAndIndexIdOnOrderBy = true))
            try {
                val events = List(400) { rnd.smallEvent(it + 1) }
                store.batchInsert(events)
                val newestFirst = events.sortedWith(compareByDescending<Event> { it.createdAt }.thenBy { it.id })
                repeat(4_000) { round ->
                    val filters = List(1 + rnd.nextInt(3)) { rnd.filter(events.size) }
                    val got = store.query<Event>(filters)
                    val gotIds = got.mapTo(HashSet()) { it.id }
                    val label = "round $round: ${filters.map { it.toJson() }}"
                    assertEquals(got.size, gotIds.size, "twice in one answer, $label")
                    assertTrue(got.all { e -> filters.any { it.match(e) } }, "one that matches no filter, $label")
                    val answers =
                        filters.map { f ->
                            val matching = newestFirst.filter(f::match)
                            f.limit?.let { matching.take(it) } ?: matching
                        }
                    if (filters.all { it.limit == null || (it.tags == null && it.tagsAll == null) }) {
                        val expected = answers.flatten().mapTo(HashSet()) { it.id }
                        assertEquals(emptySet(), expected - gotIds, "missed by the store, $label")
                        assertEquals(emptySet(), gotIds - expected, "only in the store, $label")
                    } else if (filters.size == 1) {
                        assertEquals(answers.single().map { it.createdAt }, got.map { it.createdAt }, label)
                    }
                    val index = FilterIndex<String>()
                    index.register(filters, "s")
                    events.forEach { e ->
                        if (filters.any { it.match(e) }) assertTrue(index.candidatesFor(e).contains("s"), "index misses ${e.toJson()}, $label")
                    }
                }
            } finally {
                store.close()
            }
        }

    @Test
    fun anyFilterSurvivesTheWire() {
        val rnd = Random(5)
        repeat(20_000) {
            val filters = List(1 + rnd.nextInt(3)) { rnd.filter(100) }
            val json = OptimizedJsonMapper.toJson(ReqCmd("s", filters))
            val back = OptimizedJsonMapper.fromJsonToCommand(json) as ReqCmd
            assertContentEquals(filters.map { it.toJson() }, back.filters.map { it.toJson() }, json)
        }
    }
}
