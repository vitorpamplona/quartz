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

import com.vitorpamplona.quartz.utils.ByteArrayOutputStream

/**
 * Pure (transport-free) encoders and decoders for the git `git-upload-pack`
 * protocol-v2 exchanges. Kept separate from [GitSmartHttpTransport] so the wire
 * formats can be unit-tested against captured server bytes without any network.
 */
object GitUploadPack {
    fun lsRefsRequest(objectFormat: String): ByteArray =
        PktLines.build {
            write(PktLines.dataLine("command=ls-refs\n"))
            write(PktLines.dataLine("object-format=$objectFormat\n"))
            write(PktLines.DELIM)
            write(PktLines.dataLine("symrefs\n"))
            write(PktLines.dataLine("peel\n"))
            write(PktLines.dataLine("ref-prefix HEAD\n"))
            write(PktLines.dataLine("ref-prefix refs/heads/\n"))
            write(PktLines.dataLine("ref-prefix refs/tags/\n"))
            write(PktLines.FLUSH)
        }

    fun fetchRequest(
        objectFormat: String,
        wants: List<String>,
        deepen: Int?,
        filter: String?,
    ): ByteArray =
        PktLines.build {
            write(PktLines.dataLine("command=fetch\n"))
            write(PktLines.dataLine("object-format=$objectFormat\n"))
            write(PktLines.DELIM)
            write(PktLines.dataLine("no-progress\n"))
            wants.forEach { write(PktLines.dataLine("want $it\n")) }
            if (deepen != null) write(PktLines.dataLine("deepen $deepen\n"))
            if (filter != null) write(PktLines.dataLine("filter $filter\n"))
            write(PktLines.dataLine("done\n"))
            write(PktLines.FLUSH)
        }

    /**
     * A `fetch` that also says what the client [haves], so the server sends only the objects
     * reachable from [wants] and not from them: a branch's own commits on top of a known base.
     */
    fun fetchRequest(
        objectFormat: String,
        wants: List<String>,
        haves: List<String>,
        deepen: Int?,
        filter: String?,
    ): ByteArray =
        PktLines.build {
            write(PktLines.dataLine("command=fetch\n"))
            write(PktLines.dataLine("object-format=$objectFormat\n"))
            write(PktLines.DELIM)
            write(PktLines.dataLine("no-progress\n"))
            wants.forEach { write(PktLines.dataLine("want $it\n")) }
            haves.forEach { write(PktLines.dataLine("have $it\n")) }
            if (deepen != null) write(PktLines.dataLine("deepen $deepen\n"))
            if (filter != null) write(PktLines.dataLine("filter $filter\n"))
            write(PktLines.dataLine("done\n"))
            write(PktLines.FLUSH)
        }

    fun parseCapabilities(lines: List<PktLine>): GitCapabilities {
        var agent: String? = null
        var objectFormat = "sha1"
        var supportsLsRefs = false
        var fetchFeatures = emptySet<String>()
        var hadFetch = false

        for (line in lines) {
            if (line !is PktLine.Data) continue
            val text = line.text()
            if (text.startsWith("# service=")) continue
            val eq = text.indexOf('=')
            val key = if (eq >= 0) text.substring(0, eq) else text
            val value = if (eq >= 0) text.substring(eq + 1) else ""
            when (key) {
                "agent" -> {
                    agent = value
                }

                "object-format" -> {
                    if (value.isNotBlank()) objectFormat = value.trim()
                }

                "ls-refs" -> {
                    supportsLsRefs = true
                }

                "fetch" -> {
                    hadFetch = true
                    fetchFeatures =
                        value
                            .split(' ')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .toSet()
                }
            }
        }

        return GitCapabilities(agent, objectFormat, supportsLsRefs, fetchFeatures).also { it.rawHadFetch = hadFetch }
    }

    fun parseRefs(lines: List<PktLine>): List<GitRef> {
        val refs = ArrayList<GitRef>()
        for (line in lines) {
            if (line !is PktLine.Data) continue
            val text = line.text()
            if (text.isEmpty()) continue
            val parts = text.split(' ')
            if (parts.size < 2) continue
            var symref: String? = null
            var peeled: String? = null
            for (i in 2 until parts.size) {
                val attr = parts[i]
                if (attr.startsWith("symref-target:")) symref = attr.substringAfter("symref-target:")
                if (attr.startsWith("peeled:")) peeled = attr.substringAfter("peeled:")
            }
            refs.add(GitRef(parts[0], parts[1], symref, peeled))
        }
        return refs
    }

    /** Demuxes the sideband-64k `packfile` section of a fetch response into raw pack bytes. */
    fun extractPack(lines: List<PktLine>): ByteArray {
        val pack = ByteArrayOutputStream()
        val errors = StringBuilder()
        var inPack = false
        for (line in lines) {
            when (line) {
                is PktLine.Flush -> {
                    if (inPack) break
                }

                // section separator
                is PktLine.Delim -> {}

                is PktLine.ResponseEnd -> {
                    if (inPack) break
                }

                is PktLine.Data -> {
                    if (!inPack) {
                        val text = line.text()
                        if (text == "packfile") inPack = true
                        if (text.startsWith("ERR ")) throw GitHttpException("git server error: ${text.removePrefix("ERR ")}")
                        continue
                    }
                    val payload = line.payload
                    if (payload.isEmpty()) continue
                    when (payload[0].toInt() and 0xFF) {
                        // pack data
                        1 -> {
                            pack.write(payload, 1, payload.size - 1)
                        }

                        // progress
                        2 -> {}

                        3 -> {
                            errors.append(payload.decodeToString(1, payload.size))
                        } // fatal
                    }
                }
            }
        }
        if (errors.isNotEmpty()) throw GitHttpException("git server error: $errors")
        val bytes = pack.toByteArray()
        if (bytes.size < 4) throw GitHttpException("empty packfile in fetch response")
        return bytes
    }

    /**
     * The `packfile` section of a fetch response read from [response] as it arrives: the pack
     * bytes of sideband channel 1, demuxed frame by frame, so a large pack is never held whole.
     * The sections before it (acknowledgments, shallow-info) are skipped; an `ERR` line, or a
     * fatal message on channel 3, is a [GitHttpException] when it is read.
     */
    fun packSource(response: GitByteSource): GitByteSource = SidebandPackSource(response)

    private class SidebandPackSource(
        private val response: GitByteSource,
    ) : GitByteSource {
        private var started = false
        private var finished = false
        private var frame: ByteArray = ByteArray(0)
        private var pos = 0

        private fun start() {
            started = true
            while (true) {
                when (val line = PktLines.read(response)) {
                    null, is PktLine.ResponseEnd -> {
                        throw GitHttpException("empty packfile in fetch response")
                    }

                    is PktLine.Data -> {
                        val text = line.text()
                        if (text == "packfile") return
                        if (text.startsWith("ERR ")) throw GitHttpException("git server error: ${text.removePrefix("ERR ")}")
                    }

                    else -> {} // flush or delim between sections
                }
            }
        }

        /** Moves to the next frame of pack data; false at the end of the pack. */
        private fun nextFrame(): Boolean {
            if (!started) start()
            while (!finished) {
                when (val line = PktLines.read(response)) {
                    null, is PktLine.Flush, is PktLine.ResponseEnd -> {
                        finished = true
                    }

                    is PktLine.Delim -> {}

                    is PktLine.Data -> {
                        val payload = line.payload
                        if (payload.isEmpty()) continue
                        when (payload[0].toInt() and 0xFF) {
                            1 -> {
                                frame = payload
                                pos = 1
                                if (pos < frame.size) return true
                            }

                            // progress
                            2 -> {}

                            3 -> {
                                throw GitHttpException("git server error: ${payload.decodeToString(1, payload.size)}")
                            }
                        }
                    }
                }
            }
            return false
        }

        override fun read(
            dest: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            if (length == 0) return 0
            if (pos >= frame.size && !nextFrame()) return -1
            val n = minOf(length, frame.size - pos)
            frame.copyInto(dest, offset, pos, pos + n)
            pos += n
            return n
        }

        /** What is left of the current sideband frame: it is already in memory. */
        override fun available(): Int = frame.size - pos
    }
}
