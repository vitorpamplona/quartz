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
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import java.lang.management.ManagementFactory
import java.util.Random
import kotlin.test.Test

/**
 * `AdvertisedRelayListEvent.allWriteRelaysNorm()` / `allReadRelaysNorm()` per call, over the
 * synthetic kind-10002 events, against parsing the tags in place (what the methods did on every
 * call before they were memoized). The outbox model calls these per followed author on every
 * feed assembly, so the same event is asked many times.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.RelayListReadBenchmark" -PgcBench=1 -i`
 */
class RelayListReadBenchmark {
    private val enabled = System.getProperty("gcBench") != null

    @Test
    fun relayListReads() {
        if (!enabled) return
        // The startup corpus carries no kind 10002, so build 2,000 lists the shape real ones
        // have: 2-12 relays out of a pool of 300 hosts, a third each read-only, write-only, both.
        val rnd = Random(10002)
        val hosts = List(300) { "wss://relay-$it.example${if (it % 3 == 0) ".com/" else ".net"}" }
        val lists =
            List(2_000) { i ->
                val tags =
                    Array(2 + rnd.nextInt(11)) {
                        val url = hosts[rnd.nextInt(hosts.size)]
                        when (rnd.nextInt(3)) {
                            0 -> arrayOf("r", url, "read")
                            1 -> arrayOf("r", url, "write")
                            else -> arrayOf("r", url)
                        }
                    }
                AdvertisedRelayListEvent(i.toString().padStart(64, '0'), i.toString().padStart(64, '1'), 1L, tags, "", "00".repeat(64))
            }
        val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
        var sink = 0

        fun pass(f: (AdvertisedRelayListEvent) -> Int): Pair<Long, Long> {
            val id = Thread.currentThread().threadId()
            val a0 = threads.getThreadAllocatedBytes(id)
            val t0 = System.nanoTime()
            for (e in lists) sink += f(e)
            return (System.nanoTime() - t0) to (threads.getThreadAllocatedBytes(id) - a0)
        }
        val parse: (AdvertisedRelayListEvent) -> Int = { e ->
            (e.tags.mapNotNull(AdvertisedRelayInfo::parseWriteNormUnfiltered).size) +
                (e.tags.mapNotNull(AdvertisedRelayInfo::parseReadNormUnfiltered).size)
        }
        val method: (AdvertisedRelayListEvent) -> Int = { e -> (e.allWriteRelaysNorm()?.size ?: 0) + (e.allReadRelaysNorm()?.size ?: 0) }
        repeat(5) {
            pass(parse)
            pass(method)
        }
        var bestParse = Long.MAX_VALUE to 0L
        var bestMethod = Long.MAX_VALUE to 0L
        repeat(15) {
            val p = pass(parse)
            if (p.first < bestParse.first) bestParse = p
            val m = pass(method)
            if (m.first < bestMethod.first) bestMethod = m
        }
        val n = lists.size
        println("=== kind 10002 write+read relays, ${lists.size} events, mean ${lists.sumOf { it.tags.size } / maxOf(n, 1)} tags ===")
        println("  parse in place        %8.1f ns/event  %6d B/event".format(bestParse.first.toDouble() / n, bestParse.second / n))
        println("  all*RelaysNorm()      %8.1f ns/event  %6d B/event".format(bestMethod.first.toDouble() / n, bestMethod.second / n))
        if (sink == -1) println(sink)
    }
}
