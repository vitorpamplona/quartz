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

import com.sun.management.OperatingSystemMXBean
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip01Core.store.verifyAndInsert
import com.vitorpamplona.quartz.nip01Core.store.verifyAndInsertAll
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/**
 * What a crawl or a sync pays to verify and store real events: [EVENTS] of the startup capture
 * into an empty SQLite store on disk, then the same events again, twice, as they come from the
 * author's other write relays. Reports wall time and the whole process's CPU time per event.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.VerifyAndInsertBenchmark" -PrunLoadBenchmark=true -i`
 */
class VerifyAndInsertBenchmark {
    companion object {
        const val EVENTS = 10_000
    }

    private val os = ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean

    private fun corpus(): List<Event> {
        val stream = javaClass.classLoader!!.getResourceAsStream("nostr_vitor_startup_data.json.gz")!!
        return GZIPInputStream(stream).use { OptimizedJsonMapper.fromJsonToEventList(it.readBytes().toString(Charsets.UTF_8)) }.distinctBy { it.id }.take(EVENTS)
    }

    private fun run(
        label: String,
        report: Boolean,
        events: List<Event>,
        store: suspend EventStore.(List<Event>) -> Unit,
    ) = runBlocking {
        val dir = Files.createTempDirectory("verify-and-insert").toFile()
        try {
            EventStore(dir.resolve("events.db").path).use { db ->
                for (pass in listOf("new", "duplicates", "duplicates again")) {
                    val cpu = os.processCpuTime
                    val wall = System.nanoTime()
                    db.store(events)
                    val wallNs = System.nanoTime() - wall
                    val cpuNs = os.processCpuTime - cpu
                    if (report) println("  INGEST %-12s %-17s %8.1f us cpu %8.1f us wall per event".format(label, pass, cpuNs / 1e3 / events.size, wallNs / 1e3 / events.size))
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun verifyAndStore() {
        if (System.getProperty("runLoadBenchmark") != "true") return
        val events = corpus()
        for (report in listOf(false, true, true)) {
            run("one by one", report, events) { all -> all.forEach { verifyAndInsert(it) } }
            run("batches 256", report, events) { all -> all.chunked(256).forEach { verifyAndInsertAll(it) } }
        }
    }
}
