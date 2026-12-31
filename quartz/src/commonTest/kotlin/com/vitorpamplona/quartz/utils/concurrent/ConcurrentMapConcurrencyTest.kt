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
package com.vitorpamplona.quartz.utils.concurrent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [ConcurrentMap]'s compound operations with [WORKERS] threads on the same few keys, on every
 * target (the web has one thread, where these only check the results). Off the JVM they are
 * hand-rolled over a striped table, so a lost update here is ours.
 */
class ConcurrentMapConcurrencyTest {
    private companion object {
        const val WORKERS = 4
        const val ROUNDS = 20_000
    }

    /** Two of the same [n] are equal without being the same instance. */
    private data class Value(
        val n: Int,
    )

    private fun <R> inParallel(
        job: (worker: Int) -> R,
        check: (List<R>) -> Unit,
    ) = runTest {
        check(withContext(Dispatchers.Default) { List(WORKERS) { worker -> async { job(worker) } }.awaitAll() })
    }

    @Test
    fun mergeLosesNoUpdate() {
        val map = ConcurrentMap<Int, Int>()
        inParallel({ repeat(ROUNDS) { map.merge(it % 5, 1) { old, new -> old + new } } }) {
            for (key in 0 until 5) assertEquals(WORKERS * ROUNDS / 5, map[key])
        }
    }

    @Test
    fun mergeLosesNoUpdateWhileTheTableGrows() {
        val map = ConcurrentMap<Int, Int>()
        inParallel({ repeat(ROUNDS) { map.merge(it, 1) { old, new -> old + new } } }) {
            assertEquals(ROUNDS, map.size())
            assertTrue(map.snapshot().values.all { it == WORKERS })
        }
    }

    @Test
    fun getOrPutGivesEveryCallerTheSameInstance() {
        val map = ConcurrentMap<Int, Value>()
        inParallel({ List(2_000) { key -> map.getOrPut(key) { Value(key) } } }) { seen ->
            assertEquals(2_000, map.size())
            seen.forEach { values -> values.forEachIndexed { key, value -> assertSame(map[key], value) } }
        }
    }

    @Test
    fun getOrPutAndRemoveBalance() {
        val map = ConcurrentMap<Int, Value>()
        inParallel({ worker ->
            var put = 0
            var removed = 0
            repeat(ROUNDS) {
                val mine = Value(worker)
                if (map.getOrPut(it % 3) { mine } === mine) put++
                if (map.remove((it + worker) % 3) != null) removed++
            }
            put - removed
        }) { left ->
            assertEquals(left.sum(), map.size())
            assertEquals(map.size(), map.snapshot().size)
        }
    }

    @Test
    fun putIfAbsentAndConditionalRemoveBalance() {
        val map = ConcurrentMap<Int, Value>()
        inParallel({ worker ->
            var put = 0
            var removed = 0
            repeat(ROUNDS) {
                if (map.putIfAbsent(it % 3, Value(worker)) == null) put++
                // Only what this worker's value equals: never another worker's entry.
                if (map.remove(it % 3, Value(worker))) removed++
            }
            // Nobody else removes this worker's entries, so it has removed every one it put.
            assertEquals(put, removed)
            put
        }) { put ->
            assertTrue(put.sum() > 0)
            assertEquals(0, map.size())
        }
    }

    @Test
    fun copiesStayConsistentWhileOthersWrite() {
        val map = ConcurrentMap<Int, Int>()
        repeat(100) { map[it] = it }
        inParallel({ worker ->
            if (worker % 2 == 0) {
                repeat(ROUNDS) {
                    map[1_000 + worker * ROUNDS + it] = it
                    map.remove(1_000 + worker * ROUNDS + it)
                }
            } else {
                repeat(500) {
                    // What callers do with it: a collection that trusts its own size.
                    assertTrue(
                        map
                            .asMap()
                            .values
                            .toList()
                            .size >= 100,
                    )
                    assertTrue(
                        map
                            .asMap()
                            .entries
                            .sortedByDescending { it.value }
                            .size >= 100,
                    )
                    assertTrue(map.snapshot().keys.containsAll((0 until 100).toList()))
                    var seen = 0
                    map.forEachEntry { key, _ -> if (key < 100) seen++ }
                    assertEquals(100, seen)
                }
            }
        }) { assertEquals(100, map.size()) }
    }

    @Test
    fun conditionalRemoveComparesByEquality() {
        val map = ConcurrentMap<String, Value>()
        map["a"] = Value(1)
        assertFalse(map.remove("a", Value(2)))
        assertFalse(map.remove("missing", Value(1)))
        assertTrue(map.remove("a", Value(1)))
        assertNull(map["a"])
    }

    @Test
    fun compoundOperationsMayCallTheMap() {
        val map = ConcurrentMap<String, Int>()
        assertEquals(1, map.getOrPut("a") { 1 })
        map.forEachEntry { key, _ -> map.remove(key) }
        assertEquals(0, map.size())
        map["a"] = 1
        map["b"] = 10
        assertEquals(13, map.merge("a", 2) { old, new -> old + new + (map["b"] ?: 0) })
    }
}
