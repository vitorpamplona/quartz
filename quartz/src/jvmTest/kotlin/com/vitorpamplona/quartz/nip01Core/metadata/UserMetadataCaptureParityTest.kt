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

import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import java.util.zip.GZIPInputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * [MetadataEvent.contactMetaData] against the kotlinx.serialization decode it replaced
 * ([UserMetadataParity.reference]) over every kind-0 content of the recorded startup capture
 * ([CORPUS]), every prefix of a sample of them, and random edits of all of them. The two must
 * build the same [UserMetadata], field for field, and reject the same inputs.
 */
class UserMetadataCaptureParityTest {
    @Test
    fun everyCapturedProfileMatchesKotlinx() {
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly { for (content in contents()) UserMetadataParity.compare(content, t) }
        println(t.report("captured profiles"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
        assertTrue(t.inputs > 3_000, "expected the capture's kind 0s, got ${t.inputs}")
    }

    @Test
    fun everyTruncationMatchesKotlinx() {
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly {
            for (content in contents().filter { it.length < 2_000 }.take(200)) {
                for (k in 0..content.length) UserMetadataParity.compare(content.substring(0, k), t)
            }
        }
        println(t.report("truncations"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
    }

    @Test
    fun randomEditsMatchKotlinx() {
        val rnd = Random(20261224)
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly {
            for (content in contents() + UserMetadataParityTest.documents().filter { it.length < 10_000 }) {
                if (content.isEmpty()) continue
                repeat(40) {
                    val sb = StringBuilder(content)
                    repeat(1 + rnd.nextInt(3)) {
                        val p = rnd.nextInt(sb.length + 1)
                        val c = MUTATION_CHARS[rnd.nextInt(MUTATION_CHARS.length)]
                        when (rnd.nextInt(5)) {
                            0 -> {
                                if (p < sb.length) sb.deleteCharAt(p)
                            }

                            1 -> {
                                sb.insert(p, c)
                            }

                            2 -> {
                                if (p < sb.length) sb.setCharAt(p, c)
                            }

                            3 -> {
                                sb.insert(p, MUTATION_WORDS[rnd.nextInt(MUTATION_WORDS.size)])
                            }

                            else -> {
                                if (p < sb.length) {
                                    val q = rnd.nextInt(sb.length)
                                    val x = sb[p]
                                    sb.setCharAt(p, sb[q])
                                    sb.setCharAt(q, x)
                                }
                            }
                        }
                    }
                    UserMetadataParity.compare(sb.toString(), t)
                }
            }
        }
        println(t.report("random edits"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
        assertTrue(t.accepted > 10_000 && t.rejected > 10_000, t.report("random edits"))
    }

    companion object {
        const val CORPUS = "nostr_vitor_startup_data.json.gz"
        const val MUTATION_CHARS = "\"\\{}[],: \n\t\u0000\u0001au0-9.eE+-nlftrTFNé\uD83D❤'~"
        val MUTATION_WORDS =
            listOf(
                "null",
                "true",
                "\"name\":",
                "\"birthday\":{\"year\":",
                "\"bot\":",
                "\\u00",
                "\\\"",
                "[\"",
                "{\"a\":",
                "]}",
                ",,",
                "1e5",
                "-0",
                "\"",
            )

        private var cached: List<String>? = null

        /** The content of every kind-0 event in the capture, in order. */
        fun contents(): List<String> = cached ?: readContents().also { cached = it }

        private fun readContents(): List<String> {
            val stream =
                UserMetadataCaptureParityTest::class.java.classLoader?.getResourceAsStream(CORPUS)
                    ?: throw IllegalStateException("corpus $CORPUS missing from the test classpath")
            val out = ArrayList<String>()
            // The capture is one JSON array of events: cut each top-level object out and keep the kind 0s.
            GZIPInputStream(stream).bufferedReader().use { reader ->
                val buf = CharArray(1 shl 16)
                val sb = StringBuilder()
                var depth = 0
                var inStr = false
                var esc = false
                var n = reader.read(buf)
                while (n > 0) {
                    for (i in 0 until n) {
                        val c = buf[i]
                        if (depth > 0) sb.append(c)
                        when {
                            esc -> {
                                esc = false
                            }

                            c == '\\' && inStr -> {
                                esc = true
                            }

                            c == '"' -> {
                                inStr = !inStr
                            }

                            inStr -> {}

                            c == '{' -> {
                                if (depth == 0) sb.append(c)
                                depth++
                            }

                            c == '}' -> {
                                depth--
                                if (depth == 0) {
                                    val event = OptimizedJsonMapper.fromJson(sb.toString())
                                    if (event.kind == MetadataEvent.KIND) out += event.content
                                    sb.setLength(0)
                                }
                            }
                        }
                    }
                    n = reader.read(buf)
                }
            }
            return out
        }
    }
}
