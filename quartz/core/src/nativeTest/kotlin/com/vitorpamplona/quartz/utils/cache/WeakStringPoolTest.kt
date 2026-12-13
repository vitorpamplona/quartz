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
@file:OptIn(NativeRuntimeApi::class, ObsoleteWorkersApi::class)

package com.vitorpamplona.quartz.utils.cache

import com.vitorpamplona.quartz.utils.internIfPossible
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WeakStringPoolTest {
    /** A fresh instance with the same characters (string literals are shared constants). */
    private fun copyOf(s: String) = StringBuilder(s).toString()

    @Test
    fun equalStringsResolveToTheFirstInstance() {
        val pool = WeakStringPool()
        val first = copyOf("a".repeat(64))
        val second = copyOf("a".repeat(64))
        assertNotSame(first, second)

        assertSame(first, pool.intern(first))
        assertSame(first, pool.intern(second))
        assertEquals(1, pool.size())
    }

    @Test
    fun aLiteralCanBePooled() {
        val pool = WeakStringPool()
        // Literals are permanent objects; a weak reference to one must still work.
        assertSame("p", pool.intern("p"))
        assertSame("p", pool.intern(copyOf("p")))
    }

    @Test
    fun internIfPossibleSharesInstancesOnNative() {
        val value = "native-intern-" + "f".repeat(50)
        val first = copyOf(value)
        assertSame(first, first.internIfPossible())
        assertSame(first, copyOf(value).internIfPossible())
    }

    @Test
    fun stringsNobodyHoldsLeaveThePool() {
        val pool = WeakStringPool()
        // Without the rebuild the pool would hold all 20,000.
        for (round in 0 until 20) {
            internAndDiscard(pool, "round$round", 1_000)
            GC.collect()
        }
        assertTrue(pool.size() < 4 * WeakStringPool.MIN_REBUILD_SIZE, "dead strings should be swept, still ${pool.size()}")
    }

    @Test
    fun liveStringsSurviveRebuilds() {
        val pool = WeakStringPool()
        val kept = List(2_000) { copyOf("kept-$it") }
        kept.forEach { assertSame(it, pool.intern(it)) }

        for (round in 0 until 10) {
            internAndDiscard(pool, "churn$round", 1_000)
            GC.collect()
        }

        kept.forEachIndexed { i, value -> assertSame(value, pool.intern(copyOf("kept-$i"))) }
    }

    @Test
    fun concurrentInternsAgreeOnOneInstancePerValue() {
        val pool = WeakStringPool()
        val workers = List(4) { Worker.start() }
        // Every worker races for the same 3,000 values, enough to cross several rebuilds.
        val futures =
            workers.map { worker ->
                worker.execute(TransferMode.SAFE, { pool }) { shared ->
                    List(3_000) { shared.intern(StringBuilder("v").append(it).toString()) }
                }
            }
        val results = futures.map { it.result }
        workers.forEach { it.requestTermination().result }

        for (i in 0 until 3_000) {
            val canonical = results[0][i]
            results.forEach { assertSame(canonical, it[i], "two instances handed out for v$i") }
        }
    }

    /** Interns [count] strings no one keeps, in a frame of its own so none stays on the test's stack. */
    private fun internAndDiscard(
        pool: WeakStringPool,
        prefix: String,
        count: Int,
    ) {
        for (i in 0 until count) pool.intern("$prefix-$i")
    }
}
