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

import androidx.collection.LruCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip44Encryption.Nip44v2
import java.util.Random
import kotlin.math.pow
import kotlin.test.Test

/**
 * What `SharedKeyCache`'s size buys during a NIP-17 DM sync. A gift wrap costs one ECDH with its
 * one-shot ephemeral key (always a miss, and inserted, evicting real peers) and one with the
 * seal's sender, a real peer. Peers are drawn Zipf(1.1) over 300 contacts, per account, for 1 and 3
 * accounts sharing the one process-wide cache. The cache is modelled with the same `LruCache`
 * at 200 and 1,000 slots; a miss is priced at the measured `computeConversationKey`.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.SharedKeyCacheBenchmark" -PgcBench=1 -i`
 */
class SharedKeyCacheBenchmark {
    private val enabled = System.getProperty("gcBench") != null

    @Test
    fun sharedKeyCacheSize() {
        if (!enabled) return
        val nip44 = Nip44v2()
        val me = KeyPair()
        val peers = List(64) { KeyPair().pubKey }
        var sink = 0
        repeat(2_000) { sink += nip44.computeConversationKey(me.privKey!!, peers[it % peers.size])[0] }
        var best = Long.MAX_VALUE
        repeat(9) {
            val t0 = System.nanoTime()
            repeat(500) { sink += nip44.computeConversationKey(me.privKey!!, peers[it % peers.size])[0] }
            best = minOf(best, System.nanoTime() - t0)
        }
        val ecdhUs = best / 500.0 / 1000.0
        println("=== SharedKeyCache size, NIP-17 sync model (ECDH miss = %.1f us) ===".format(ecdhUs))

        val contacts = 300
        val weights = DoubleArray(contacts) { 1.0 / (it + 1.0).pow(1.1) }
        val cdf = weights.runningReduce { a, b -> a + b }.map { it / weights.sum() }
        for (accounts in listOf(1, 3)) {
            for (cap in listOf(200, 1000)) {
                val rnd = Random(17)
                val cache = LruCache<String, Boolean>(cap)
                var peerMisses = 0
                val wraps = 5_000 * accounts
                repeat(wraps) { i ->
                    val account = i % accounts
                    cache.put("eph-$i", true) // one-shot key: always a miss, always inserted
                    val r = rnd.nextDouble()
                    var peer = cdf.indexOfFirst { it >= r }
                    if (peer < 0) peer = contacts - 1
                    val key = "a$account-p$peer"
                    if (cache[key] == null) {
                        peerMisses++
                        cache.put(key, true)
                    }
                }
                println(
                    "  accounts=%d cap=%4d  seal ECDH misses %5d / %5d wraps (%.0f%%)  ~%.0f ms of ECDH".format(
                        accounts,
                        cap,
                        peerMisses,
                        wraps,
                        100.0 * peerMisses / wraps,
                        (wraps + peerMisses) * ecdhUs / 1000.0,
                    ),
                )
            }
        }
        if (sink == 1) println(sink)
    }
}
