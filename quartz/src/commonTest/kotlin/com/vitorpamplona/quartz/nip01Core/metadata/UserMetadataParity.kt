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

import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.CancellationException

/**
 * What [MetadataEvent.contactMetaData] returned while it decoded kind 0 with kotlinx.serialization
 * (`JsonMapper.jsonInstance`, lenient, unknown keys ignored, [TolerantStringSerializer],
 * [TolerantBooleanSerializer] and [BirthdayTolerantSerializer] on the fields), and what any
 * other reader of kind 0's content must keep returning: the reference of the parity tests.
 */
object UserMetadataParity {
    fun reference(content: String): UserMetadata? =
        if (content.isBlank()) {
            UserMetadata()
        } else {
            try {
                JsonMapper.jsonInstance.decodeFromString(UserMetadata.serializer(), content)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        }

    /** What [MetadataEvent.contactMetaData] returns for [content] now. */
    fun candidate(content: String): UserMetadata? = metadataEvent(content).contactMetaData()

    fun metadataEvent(content: String) =
        MetadataEvent(
            id = "ed269c23907649461da4b0fe109eed689ed1a562d33873b97ed01496dd02b87c",
            pubKey = "932614571afcbad4d17a191ee281e39eebbb41b93fac8fd87829622aeb112f4d",
            createdAt = 1L,
            tags = emptyArray(),
            content = content,
            sig = "00".repeat(64),
        )

    /** Every field, with a null told apart from the text "null" and an empty birthday from none. */
    fun describe(m: UserMetadata?): String {
        if (m == null) return "REJECTED"

        fun s(v: Any?) = if (v == null) "-" else "<$v>"
        val birthday = m.birthday?.let { "B(${s(it.year)},${s(it.month)},${s(it.day)})" } ?: "-"
        return listOf(
            s(m.name),
            s(m.displayName),
            s(m.picture),
            s(m.banner),
            s(m.website),
            s(m.about),
            s(m.bot),
            s(m.pronouns),
            birthday,
            s(m.nip05),
            s(m.domain),
            s(m.lud06),
            s(m.lud16),
            s(m.clinkOffer),
            s(m.twitter),
        ).joinToString("|")
    }

    class Tally {
        var inputs = 0
        var accepted = 0
        var rejected = 0
        val mismatches = mutableListOf<String>()

        fun report(name: String) = "$name: $inputs inputs, kotlinx accepted $accepted, rejected $rejected, ${mismatches.size} mismatches"
    }

    /** Compares the two readers on [content], quietly: most corpus inputs are meant to be malformed. */
    fun compare(
        content: String,
        t: Tally,
    ) {
        val expected = describe(reference(content))
        val got = describe(candidate(content))
        t.inputs++
        if (expected == "REJECTED") t.rejected++ else t.accepted++
        if (expected != got && t.mismatches.size < 50) {
            val shown = if (content.length > 300) content.take(300) + "…(${content.length} chars)" else content
            t.mismatches += "input: $shown\n  kotlinx: $expected\n  reader:  $got"
        }
    }

    inline fun <T> quietly(block: () -> T): T {
        val level = Log.minLevel
        Log.minLevel = LogLevel.ERROR
        try {
            return block()
        } finally {
            Log.minLevel = level
        }
    }
}
