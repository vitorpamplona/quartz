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
import java.util.Random
import kotlin.test.Test

/**
 * `Filter.match` cost per event for filters with 10, 100 and 1,000 authors (and `#p` values),
 * hit and miss. This is the live fan-out, paging, negentropy and projection check, one call per
 * event per candidate filter. Events and keys are random 64-char hex, like real ones.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.FilterMatchBenchmark" -PrunLoadBenchmark=true -i`
 */
class FilterMatchBenchmark {
    private val enabled = System.getProperty("runLoadBenchmark") == "true"

    private val rnd = Random(42)

    private fun hex(): String {
        val sb = StringBuilder(64)
        repeat(64) { sb.append("0123456789abcdef"[rnd.nextInt(16)]) }
        return sb.toString()
    }

    private fun event(
        pubKey: String,
        pTag: String,
    ) = Event(hex(), pubKey, 1_000L, 1, arrayOf(arrayOf("p", pTag), arrayOf("e", hex())), "", "00".repeat(64))

    private fun nsPerMatch(
        filter: Filter,
        events: Array<Event>,
    ): Double {
        var sink = 0
        // warm up, then take the best of 7 passes
        repeat(20) { for (e in events) if (filter.match(e)) sink++ }
        var best = Long.MAX_VALUE
        repeat(7) {
            val start = System.nanoTime()
            for (rep in 0 until 10) for (e in events) if (filter.match(e)) sink++
            val t = System.nanoTime() - start
            if (t < best) best = t
        }
        if (sink == -1) println(sink)
        return best.toDouble() / (events.size * 10)
    }

    @Test
    fun filterMatch() {
        if (!enabled) {
            println("[skip] filterMatch — benchmark. Enable with -PrunLoadBenchmark=true")
            return
        }
        println("=== Filter.match ns/event ===")
        for (n in listOf(10, 100, 1000)) {
            val keys = List(n) { hex() }
            val hits = Array(2_000) { i -> event(keys[i % n], keys[(i * 7) % n]) }
            val misses = Array(2_000) { event(hex(), hex()) }
            val byAuthors = Filter(kinds = listOf(1), authors = keys)
            val byP = Filter(kinds = listOf(1), tags = mapOf("p" to keys))
            println(
                "  n=%-5d authors hit %8.1f  miss %8.1f   #p hit %8.1f  miss %8.1f".format(
                    n,
                    nsPerMatch(byAuthors, hits),
                    nsPerMatch(byAuthors, misses),
                    nsPerMatch(byP, hits),
                    nsPerMatch(byP, misses),
                ),
            )
        }
    }
}
