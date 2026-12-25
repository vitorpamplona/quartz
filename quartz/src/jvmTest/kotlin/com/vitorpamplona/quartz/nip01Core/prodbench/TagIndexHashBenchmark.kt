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
package com.vitorpamplona.quartz.nip01Core.prodbench

import com.sun.management.ThreadMXBean
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.store.sqlite.TagNameValueHasher
import java.lang.management.ManagementFactory
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/**
 * The store's per-insert tag-hash loop (`EventIndexesModule.insert`), old vs new, over the real
 * corpus' tags, in one JVM: `hash(name, value)` into an `ArrayList<Long>` vs `hashTag` into a
 * `LongArray`. Every tag with a value is hashed, an upper bound on what `shouldIndex` keeps.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.TagIndexHashBenchmark" -PgcBench=1 -i`
 */
class TagIndexHashBenchmark {
    private val enabled = System.getProperty("gcBench") != null

    @Test
    fun tagIndexHash() {
        if (!enabled) return
        val events =
            GZIPInputStream(javaClass.classLoader!!.getResourceAsStream("nostr_vitor_startup_data.json.gz")!!).use { s ->
                OptimizedJsonMapper.fromJsonToEventList(s.bufferedReader().readText())
            }
        val hasher = TagNameValueHasher(42L)
        val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
        var sink = 0L

        fun old(e: Event) {
            val list = ArrayList<Long>()
            for (tag in e.tags) if (tag.size > 1) list.add(hasher.hash(tag[0], tag[1]))
            list.sort()
            list.forEach { sink += it }
        }

        fun new(e: Event) {
            val tags = e.tags
            val arr = LongArray(tags.size)
            var n = 0
            for (tag in tags) if (tag.size > 1) arr[n++] = hasher.hashTag(tag[0], tag[1])
            arr.sort(0, n)
            for (i in 0 until n) sink += arr[i]
        }

        fun pass(f: (Event) -> Unit): Pair<Long, Long> {
            val id = Thread.currentThread().threadId()
            val a0 = threads.getThreadAllocatedBytes(id)
            val t0 = System.nanoTime()
            for (e in events) f(e)
            return (System.nanoTime() - t0) to (threads.getThreadAllocatedBytes(id) - a0)
        }
        repeat(5) {
            pass(::old)
            pass(::new)
        }
        var bestOld = Long.MAX_VALUE to 0L
        var bestNew = Long.MAX_VALUE to 0L
        repeat(15) {
            val o = pass(::old)
            if (o.first < bestOld.first) bestOld = o
            val n = pass(::new)
            if (n.first < bestNew.first) bestNew = n
        }
        val tagCount = events.sumOf { e -> e.tags.count { it.size > 1 } }
        println("=== store tag-hash loop, ${events.size} events, $tagCount tags ===")
        println("  old hash()+ArrayList<Long>  %7.1f ns/event  %6d B/event".format(bestOld.first.toDouble() / events.size, bestOld.second / events.size))
        println("  new hashTag()+LongArray     %7.1f ns/event  %6d B/event".format(bestNew.first.toDouble() / events.size, bestNew.second / events.size))
        if (sink == 1L) println(sink)
    }
}
