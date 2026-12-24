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
package com.vitorpamplona.quartz.nip89AppHandlers.definition

import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * [AppDefinitionEvent.appMetaData] parses `content` once, and keeps a null answer too: a
 * malformed body is neither parsed nor logged again on the next read. Each failed parse logs
 * one warning, so the warnings count the parses.
 */
class AppDefinitionMetadataCacheTest {
    private val originalSink = Log.sink
    private val originalMinLevel = Log.minLevel

    @AfterTest
    fun restore() {
        Log.sink = originalSink
        Log.minLevel = originalMinLevel
    }

    private val author = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val id = "00".repeat(32)
    private val sig = "00".repeat(64)

    private fun app(content: String) = AppDefinitionEvent(id, author, 1700000000, arrayOf(arrayOf("d", "app")), content, sig)

    @Test
    fun metadataIsParsedOnce() {
        val json = app("""{"name":"Amethyst"}""")
        assertEquals("Amethyst", json.appMetaData()?.name)
        assertSame(json.appMetaData(), json.appMetaData())

        val plain = app("Amethyst")
        assertEquals("Amethyst", plain.appMetaData()?.name)
        assertSame(plain.appMetaData(), plain.appMetaData())
    }

    @Test
    fun aMalformedBodyIsParsedOnce() {
        val event = app("{not json")
        var parses = 0
        Log.minLevel = LogLevel.DEBUG
        Log.sink = LogSink { _, tag, _, _ -> if (tag == "AppDefinitionEvent") parses++ }

        repeat(3) { assertNull(event.appMetaData()) }

        assertEquals(1, parses)
    }
}
