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

import com.vitorpamplona.quartz.nip01Core.relay.client.pool.PoolRequests
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.cache.StripedHashMap
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.getenv
import kotlin.test.Test
import kotlin.time.TimeSource

/**
 * What a write to [ConcurrentMap] costs off the JVM with [OPEN] entries in it, and what opening and
 * closing one more subscription costs [PoolRequests], whose state is in such maps.
 *
 * Opt-in: `RUN_LOAD_BENCHMARK=true quartz/build/bin/linuxX64/debugTest/test.kexe --ktest_filter="*ConcurrentMapBenchmark*"`
 */
@OptIn(ExperimentalForeignApi::class)
class ConcurrentMapBenchmark {
    private companion object {
        const val OPEN = 300
        const val RELAYS = 100
    }

    private fun measure(
        label: String,
        times: Int,
        block: (Int) -> Unit,
    ) {
        repeat(times) { block(it) }
        val best =
            (0 until 7).minOf {
                val start = TimeSource.Monotonic.markNow()
                repeat(times) { block(it) }
                start.elapsedNow().inWholeNanoseconds
            }
        println("  MAP ${label.padEnd(44)} ${best / times} ns")
    }

    @Test
    fun writes() {
        if (getenv("RUN_LOAD_BENCHMARK") == null) return
        val ids = List(OPEN) { "fleet-subscription-$it" }
        val map = ConcurrentMap<String, Any>()
        ids.forEach { map[it] = it }
        measure("overwrite", 20_000) { map[ids[it % OPEN]] = ids }
        measure("getOrPut a new key, then remove it", 20_000) {
            map.getOrPut("one-more") { ids }
            map.remove("one-more")
        }
        measure("get", 1_000_000) { map[ids[it % OPEN]] }

        measure("a new map, 16 stripes", 20_000) { StripedHashMap<String, Any>(stripes = 16).put("one", ids) }
        measure("a new map, 4 stripes", 20_000) { StripedHashMap<String, Any>(stripes = 4).put("one", ids) }

        val pool = PoolRequests()
        val filters = List(RELAYS) { NormalizedRelayUrl("wss://relay-$it.example.com/") }.associateWith { listOf(Filter(kinds = listOf(1))) }
        ids.forEach { pool.addOrUpdate(it, filters, null) }
        measure("PoolRequests: open and close a subscription", 2_000) {
            pool.addOrUpdate("one-more", filters, null)
            val relays = pool.remove("one-more")
            pool.sendToRelayIfChanged("one-more", relays) { _, _ -> }
        }
        for (relays in listOf(3, 20, RELAYS)) {
            val few = filters.entries.take(relays).associate { it.key to it.value }
            measure("PoolRequests: open, send to $relays relays and close", 2_000) {
                pool.addOrUpdate("one-more", few, null)
                pool.sendToRelayIfChanged("one-more", few.keys) { _, _ -> }
                val asked = pool.remove("one-more")
                pool.sendToRelayIfChanged("one-more", asked) { _, _ -> }
            }
        }
        measure("PoolRequests: one relay disconnects", 2_000) { pool.onDisconnected(filters.keys.first()) }
    }
}
