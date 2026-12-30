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

import com.vitorpamplona.crypto.mac.MacInstance
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip44Encryption.Nip44v2
import com.vitorpamplona.quartz.testing.SyntheticEvents
import java.lang.management.ManagementFactory
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/**
 * Per-call time and allocation of the accessors an app calls again and again on events it already
 * holds, over the recorded startup capture: a note's thread ids, a comment's parent, a repost's
 * embedded note, building a REQ filter of `a` tags, and one NIP-44 message each way.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.EventAccessorBenchmark" -PrunLoadBenchmark=true -i`
 */
class EventAccessorBenchmark {
    companion object {
        /** Results parked here so the JIT cannot drop the measured work. */
        var sink: Any? = null
    }

    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    private fun measure(
        label: String,
        n: Int,
        block: (Int) -> Unit,
    ) {
        val warmUntil = System.nanoTime() + 700_000_000
        while (System.nanoTime() < warmUntil) for (i in 0 until n) block(i)
        val rounds = maxOf(1, 200_000 / n)
        var best = Long.MAX_VALUE
        var bytes = 0L
        repeat(9) {
            val b0 = threads.getThreadAllocatedBytes(Thread.currentThread().threadId())
            val t0 = System.nanoTime()
            repeat(rounds) { for (i in 0 until n) block(i) }
            best = minOf(best, System.nanoTime() - t0)
            bytes = threads.getThreadAllocatedBytes(Thread.currentThread().threadId()) - b0
        }
        val calls = rounds.toDouble() * n
        println("  ACCESSOR %-34s %9.0f ns %9.0f B  (n=%d)".format(label, best / calls, bytes / calls, n))
    }

    @Test
    fun accessors() {
        if (System.getProperty("runLoadBenchmark") != "true") return
        val stream = javaClass.classLoader!!.getResourceAsStream("nostr_vitor_startup_data.json.gz")!!
        val all: List<Event> = GZIPInputStream(stream).use { OptimizedJsonMapper.fromJsonToEventList(it.readBytes().toString(Charsets.UTF_8)) }.distinctBy { it.id }

        val notes = all.filterIsInstance<TextNoteEvent>().filter { it.threadEventIds().isNotEmpty() }
        measure("replyingTo", notes.size) { sink = (notes[it] as BaseThreadedEvent).replyingTo() }
        measure("threadRootIdOrSelf", notes.size) { sink = notes[it].threadRootIdOrSelf() }
        measure("markedReplyTos", notes.size) { sink = notes[it].markedReplyTos() }

        val comments = all.filterIsInstance<CommentEvent>()
        if (comments.isNotEmpty()) {
            measure("comment.replyingTo", comments.size) { sink = comments[it].replyingTo() }
            measure("comment.replyingToAddressOrEvent", comments.size) { sink = comments[it].replyingToAddressOrEvent() }
        }

        val reposts = all.filterIsInstance<RepostEvent>()
        val (empty, full) = reposts.partition { it.content.isBlank() }
        if (full.isNotEmpty()) measure("repost.containedPost", full.size) { sink = full[it].containedPost() }
        if (empty.isNotEmpty()) measure("repost.containedPost, no content", empty.size) { sink = empty[it].containedPost() }

        val addresses = List(100) { "30023:${SyntheticEvents.hexId(it + 1)}:article-$it" }
        measure("Filter of 100 a tags", 100) { sink = Filter(kinds = listOf(1111), tags = mapOf("a" to addresses), limit = it) }

        val nip44 = Nip44v2()
        val key = nip44.computeConversationKey(KeyPair().privKey!!, KeyPair().pubKey)
        val text = "A direct message of an ordinary length, about as long as people write. ".repeat(3)
        val payloads = List(64) { nip44.encrypt(text, key).encodePayload() }
        measure("nip44 decrypt 210 chars", payloads.size) { sink = nip44.decrypt(payloads[it], key) }
        measure("nip44 encrypt 210 chars", payloads.size) { sink = nip44.encrypt(text, key) }
        measure("MacInstance()", 64) { sink = MacInstance("HmacSHA256", key) }
        val reused = MacInstance("HmacSHA256", key)
        measure("MacInstance.init on one instance", 64) { reused.init(key, "HmacSHA256") }
    }
}
