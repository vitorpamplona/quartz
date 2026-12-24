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

import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import java.lang.management.ManagementFactory
import kotlin.test.Test

/**
 * The first parse in a fresh test JVM (run it alone:
 * `./gradlew :quartz:jvmTest --tests "*FirstParseBenchmark"`): the kind registry's one-time setup
 * (installing every module), then the first event of a kind, then a second kind.
 */
class FirstParseBenchmark {
    @Test
    fun firstParse() {
        val note = """{"id":"0000000000000000000000000000000000000000000000000000000000000001","pubkey":"0000000000000000000000000000000000000000000000000000000000000002","created_at":1700000000,"kind":1,"tags":[],"content":"hi","sig":"00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000003"}"""
        val reaction = note.replace("\"kind\":1,", "\"kind\":7,")
        val loading = ManagementFactory.getClassLoadingMXBean()
        val c0 = loading.totalLoadedClassCount
        val tr = System.nanoTime()
        val modules = KindRegistry.modules.size
        val c1 = loading.totalLoadedClassCount
        val t0 = System.nanoTime()
        val a = OptimizedJsonMapper.fromJson(note)
        val t1 = System.nanoTime()
        val b = OptimizedJsonMapper.fromJson(reaction)
        val t2 = System.nanoTime()
        val c2 = loading.totalLoadedClassCount
        println("FIRSTPARSE registry=%.1f ms (%d modules, %d classes loaded)".format((t0 - tr) / 1e6, modules, c1 - c0))
        println("FIRSTPARSE first=%.1f ms second-kind=%.2f ms (%s, %s), %d classes loaded".format((t1 - t0) / 1e6, (t2 - t1) / 1e6, a::class.simpleName, b::class.simpleName, c2 - c1))
    }
}
