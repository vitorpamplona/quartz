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
package com.vitorpamplona.quartz.nip01Core.metadata

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import com.sun.management.ThreadMXBean as AllocationMXBean

/**
 * Kind 0's content read by kotlinx.serialization (what `contactMetaData` did) and by
 * [UserMetadataReader] (what it does), over every kind-0 content of the startup capture:
 * time per profile (median of [ROUNDS] interleaved rounds after [WARMUP]) and bytes allocated per profile.
 *
 * `./gradlew :quartz:jvmTest --tests "*UserMetadataReaderBenchmark"`
 */
class UserMetadataReaderBenchmark {
    private fun kotlinx(content: String) = UserMetadataParity.reference(content)

    // What contactMetaData() runs, minus the event: a blank content is an empty profile.
    private fun reader(content: String) = if (content.isBlank()) UserMetadata() else UserMetadataReader.read(content)

    @Test
    fun parse() {
        val contents = UserMetadataCaptureParityTest.contents()
        val chars = contents.sumOf { it.length }
        // Same answers first, so the timing compares equal work.
        for (c in contents) assertEquals(UserMetadataParity.describe(kotlinx(c)), UserMetadataParity.describe(reader(c)))

        val threads = ManagementFactory.getThreadMXBean() as AllocationMXBean

        fun pass(read: (String) -> Any?): Long {
            var sink = 0
            val start = System.nanoTime()
            for (c in contents) if (read(c) != null) sink++
            val elapsed = System.nanoTime() - start
            check(sink == contents.size)
            return elapsed
        }

        fun allocated(read: (String) -> Any?): Long {
            val before = threads.currentThreadAllocatedBytes
            pass(read)
            return threads.currentThreadAllocatedBytes - before
        }

        repeat(WARMUP) {
            pass(::kotlinx)
            pass(::reader)
        }
        // Interleaved, and alternating which goes first, so a GC or a noisy neighbour lands on
        // both sides alike: timing all of one reader's rounds before the other's swung the ratio
        // from 0.85x to 1.08x between runs on the same machine.
        val kxRounds = LongArray(ROUNDS)
        val rdRounds = LongArray(ROUNDS)
        for (r in 0 until ROUNDS) {
            if (r % 2 == 0) {
                kxRounds[r] = pass(::kotlinx)
                rdRounds[r] = pass(::reader)
            } else {
                rdRounds[r] = pass(::reader)
                kxRounds[r] = pass(::kotlinx)
            }
        }
        val kx = kxRounds.sorted()[ROUNDS / 2]
        val rd = rdRounds.sorted()[ROUNDS / 2]
        val kxBytes = allocated(::kotlinx)
        val rdBytes = allocated(::reader)

        val n = contents.size
        println("kind-0 contents: $n, ${chars / n} chars on average, java ${System.getProperty("java.version")}")
        println(String.format("%-10s %12s %10s %14s", "reader", "ns/profile", "MB/s", "bytes/profile"))
        println(String.format("%-10s %12d %10.1f %14d", "kotlinx", kx / n, chars * 2 / 1e6 / (kx / 1e9), kxBytes / n))
        println(String.format("%-10s %12d %10.1f %14d", "hand", rd / n, chars * 2 / 1e6 / (rd / 1e9), rdBytes / n))
        println(String.format("speedup %.2fx, allocation %.2fx less", kx.toDouble() / rd, kxBytes.toDouble() / rdBytes))
    }

    companion object {
        const val WARMUP = 40
        const val ROUNDS = 41
    }
}
