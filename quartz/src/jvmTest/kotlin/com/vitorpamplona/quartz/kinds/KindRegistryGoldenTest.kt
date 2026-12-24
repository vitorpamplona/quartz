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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip50Search.SearchableKinds
import com.vitorpamplona.quartz.utils.EventFactory
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every kind from 0 to 65535 as the library answers it: the class [EventFactory.create] builds
 * with no tags, the class [EventFactory.probe] answers, its [KindNames] entry, its
 * [ContentFormats] entry, whether it is in [SearchableKinds] (`S`) and its probe is a
 * [SearchableEvent] (`s`), and whether it is in [SubjectReferences.KINDS] (`R`). A kind with no
 * answer anywhere is left out.
 *
 * `kind-registry.golden` was recorded against the hand-written tables (`EventFactory`'s `when`,
 * `KindNames`' map, …) before they became views of [KindRegistry], so it pins that nothing about
 * dispatch moved. A deliberate change re-records it: delete the file and run the test.
 */
class KindRegistryGoldenTest {
    private val golden = File("src/jvmTest/resources/kind-registry.golden")

    private fun snapshot(): String {
        val sb = StringBuilder()
        val searchable = SearchableKinds.ALL.toSet()
        val empty = emptyArray<Array<String>>()
        for (kind in 0..65535) {
            val built = EventFactory.create<Event>("0", "0", 0L, kind, empty, "", "")
            val probe = EventFactory.probe(kind)
            val name = KindNames.infoFor(kind)
            val format = ContentFormats.of(kind)
            val inSearch = kind in searchable
            val subject = kind in SubjectReferences.KINDS
            val builtName = built::class.qualifiedName
            val probeName = probe::class.qualifiedName
            if (builtName == Event::class.qualifiedName && probeName == builtName && name == null && format == null && !inSearch && !subject) continue
            sb
                .append(kind)
                .append('\t')
                .append(builtName?.removePrefix("com.vitorpamplona.quartz."))
                .append('\t')
                .append(if (probeName == builtName) "=" else probeName?.removePrefix("com.vitorpamplona.quartz."))
                .append('\t')
                .append(name?.let { "${it.name}|${it.nip ?: ""}" } ?: "")
                .append('\t')
                .append(format ?: "")
                .append('\t')
                .append(if (inSearch) "S" else "")
                .append(if (probe is SearchableEvent) "s" else "")
                .append('\t')
                .append(if (subject) "R" else "")
                .append('\t')
                .append(if (EventFactory.isKnownKind(kind)) "K" else "")
                .append('\n')
        }
        return sb.toString()
    }

    @Test
    fun everyKindAnswersAsRecorded() {
        val actual = snapshot()
        // Self-bootstrapping, as IndexableContentGoldenTest: an absent file is recorded.
        if (!golden.isFile) {
            golden.parentFile.mkdirs()
            golden.writeText(actual)
            println("recorded ${actual.lines().size - 1} kinds into ${golden.path}")
            return
        }
        assertEquals(golden.readText().replace("\r\n", "\n"), actual)
    }
}
