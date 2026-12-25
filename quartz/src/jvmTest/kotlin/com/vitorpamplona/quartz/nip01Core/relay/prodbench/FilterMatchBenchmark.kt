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
import com.vitorpamplona.quartz.nip01Core.relay.filters.FilterMatcher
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

    /**
     * Best-of-15 ns per event of [Filter.match] (`filter`) and of the list-scanning
     * [FilterMatcher.match] on the same fields (`linear`), rounds interleaved so machine load
     * hits both alike.
     */
    private fun nsPerMatch(
        filter: Filter,
        events: Array<Event>,
    ): Pair<Double, Double> {
        var sink = 0

        fun viaFilter(): Long {
            val start = System.nanoTime()
            for (rep in 0 until 10) for (e in events) if (filter.match(e)) sink++
            return System.nanoTime() - start
        }

        fun linear(): Long {
            val start = System.nanoTime()
            for (rep in 0 until 10) {
                for (e in events) if (FilterMatcher.match(e, filter.ids, filter.authors, filter.kinds, filter.tags, filter.tagsAll, filter.since, filter.until)) sink++
            }
            return System.nanoTime() - start
        }
        repeat(3) {
            viaFilter()
            linear()
        }
        var bestFilter = Long.MAX_VALUE
        var bestLinear = Long.MAX_VALUE
        repeat(15) {
            bestFilter = minOf(bestFilter, viaFilter())
            bestLinear = minOf(bestLinear, linear())
        }
        if (sink == -1) println(sink)
        val per = (events.size * 10).toDouble()
        return bestFilter / per to bestLinear / per
    }

    private fun cell(r: Pair<Double, Double>) = "%7.1f vs %7.1f".format(r.second, r.first)

    @Test
    fun filterMatch() {
        if (!enabled) {
            println("[skip] filterMatch — benchmark. Enable with -PrunLoadBenchmark=true")
            return
        }
        println("=== ns/event, linear FilterMatcher.match vs Filter.match ===")
        for (n in listOf(4, 10, 16, 17, 100, 1000)) {
            val keys = List(n) { hex() }
            val hits = Array(2_000) { i -> event(keys[i % n], keys[(i * 7) % n]) }
            val misses = Array(2_000) { event(hex(), hex()) }
            val byAuthors = Filter(kinds = listOf(1), authors = keys)
            val byP = Filter(kinds = listOf(1), tags = mapOf("p" to keys))
            println(
                "  n=%-5d authors hit %s  miss %s   #p hit %s  miss %s".format(
                    n,
                    cell(nsPerMatch(byAuthors, hits)),
                    cell(nsPerMatch(byAuthors, misses)),
                    cell(nsPerMatch(byP, hits)),
                    cell(nsPerMatch(byP, misses)),
                ),
            )
        }
    }
}
