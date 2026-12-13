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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.TestResourceLoader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.utils.EventFactory
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/**
 * What turning an event's kind into its class costs: `EventFactory.create` on a real startup
 * corpus (20k events, mostly a handful of kinds), the same over every kind Quartz names (the
 * dispatch's worst spread), and whole-event JSON parsing for scale. Opt-in: `-PkindBench=1`.
 */
class KindDispatchBenchmark {
    companion object {
        const val CORPUS = "nostr_vitor_startup_data.json.gz"

        /** Results parked here so the JIT cannot drop the measured work. */
        var sink: Any? = null
    }

    private fun stage(
        label: String,
        n: Int,
        block: (Int) -> Unit,
    ) {
        repeat(6) { for (i in 0 until n) block(i) }
        val samples = LongArray(9)
        for (r in samples.indices) {
            val t0 = System.nanoTime()
            for (i in 0 until n) block(i)
            samples[r] = System.nanoTime() - t0
        }
        samples.sort()
        val perOp = samples[samples.size / 2].toDouble() / n
        println("  %-36s %8.1f ns/op".format(label, perOp))
    }

    @Test
    fun dispatch() {
        if (System.getProperty("kindBench") == null) return
        val stream = TestResourceLoader().openStream(CORPUS) ?: throw IllegalStateException("corpus $CORPUS missing")
        val events: List<Event> = GZIPInputStream(stream).use { OptimizedJsonMapper.fromJsonToEventList(it.readBytes().toString(Charsets.UTF_8)) }.take(20_000)
        val json = events.map { it.toJson() }
        val kinds = KindNames.names.keys.toIntArray()
        val empty = emptyArray<Array<String>>()
        println("\n=== ${events.size} corpus events, ${kinds.size} named kinds ===")
        stage("create (corpus)", events.size) {
            val e = events[it]
            sink = EventFactory.create<Event>(e.id, e.pubKey, e.createdAt, e.kind, e.tags, e.content, e.sig)
        }
        stage("create (every named kind)", kinds.size) {
            sink = EventFactory.create<Event>("0", "0", 0L, kinds[it], empty, "", "")
        }
        stage("json -> Event (corpus)", events.size) { sink = OptimizedJsonMapper.fromJson(json[it]) }
    }
}
