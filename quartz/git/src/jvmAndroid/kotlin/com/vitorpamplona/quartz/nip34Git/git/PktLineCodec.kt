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
package com.vitorpamplona.quartz.nip34Git.git

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * The JVM form of [PktLines], reading from an [InputStream] and building into a `java.io.ByteArrayOutputStream`.
 *
 * No `ReplaceWith` here: [read] and [build] don't map to a bare rename, so each member carries its own.
 */
@Deprecated("Use PktLines instead; each member names its replacement. Removed in 3.0.0.")
object PktLineCodec {
    /** Encodes a text payload as a single data frame (a trailing `\n` is the git convention). */
    @Deprecated("Use PktLines.dataLine instead. Removed in 3.0.0.", ReplaceWith("PktLines.dataLine(text)", "com.vitorpamplona.quartz.nip34Git.git.PktLines"))
    fun dataLine(text: String): ByteArray = PktLines.dataLine(text)

    /** Encodes a binary payload as a single data frame. */
    @Deprecated("Use PktLines.dataLine instead. Removed in 3.0.0.", ReplaceWith("PktLines.dataLine(payload)", "com.vitorpamplona.quartz.nip34Git.git.PktLines"))
    fun dataLine(payload: ByteArray): ByteArray = PktLines.dataLine(payload)

    @Deprecated("Use PktLines.FLUSH instead. Removed in 3.0.0.", ReplaceWith("PktLines.FLUSH", "com.vitorpamplona.quartz.nip34Git.git.PktLines"))
    val FLUSH: ByteArray get() = PktLines.FLUSH

    @Deprecated("Use PktLines.DELIM instead. Removed in 3.0.0.", ReplaceWith("PktLines.DELIM", "com.vitorpamplona.quartz.nip34Git.git.PktLines"))
    val DELIM: ByteArray get() = PktLines.DELIM

    /**
     * Parses a full pkt-line stream into frames. The smart-HTTP responses we
     * consume are small enough to read fully into memory before decoding.
     */
    @Deprecated("Use PktLines.parse instead. Removed in 3.0.0.", ReplaceWith("PktLines.parse(bytes)", "com.vitorpamplona.quartz.nip34Git.git.PktLines"))
    fun parse(bytes: ByteArray): List<PktLine> = PktLines.parse(bytes)

    /**
     * Reads the next frame from [input] as it arrives, or null at the end of the stream. A frame
     * cut off by the end of the stream is an [java.io.EOFException].
     */
    @Deprecated("Use PktLines.read instead. Removed in 3.0.0.", ReplaceWith("PktLines.read(input.asGitByteSource())", "com.vitorpamplona.quartz.nip34Git.git.PktLines", "com.vitorpamplona.quartz.nip34Git.git.asGitByteSource"))
    fun read(input: InputStream): PktLine? = PktLines.read(input.asGitByteSource())

    /**
     * Builds a request body by concatenating pre-encoded frames.
     *
     * Its replacement builds into a `java.io.ByteArrayOutputStream` as this does, so any [block]
     * keeps compiling; common code can use [PktLines.build], whose block writes to Quartz's own
     * `ByteArrayOutputStream` (`write(ByteArray)` and `write(Byte)`, no `write(Int)` or `writeTo`).
     */
    @Deprecated(
        "Build into a java.io.ByteArrayOutputStream, or use PktLines.build in common code. Removed in 3.0.0.",
        ReplaceWith("ByteArrayOutputStream().apply(block).toByteArray()", "java.io.ByteArrayOutputStream"),
    )
    fun build(block: ByteArrayOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().apply(block).toByteArray()
}
