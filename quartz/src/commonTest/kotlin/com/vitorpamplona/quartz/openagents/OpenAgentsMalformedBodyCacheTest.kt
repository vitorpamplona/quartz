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
package com.vitorpamplona.quartz.openagents

import com.vitorpamplona.quartz.openagents.nipCapCapabilities.discovery.CapabilityDiscoveryEvent
import com.vitorpamplona.quartz.openagents.nipExtExtensions.listing.ExtensionListingEvent
import com.vitorpamplona.quartz.openagents.nipExtExtensions.release.ExtensionReleaseEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A capability, listing or release whose body doesn't parse keeps that null answer: reading it
 * again neither parses the content again nor logs the failure again. Each failed parse logs one
 * warning under the event's tag, so the warnings count the parses.
 */
class OpenAgentsMalformedBodyCacheTest {
    private val originalSink = Log.sink
    private val originalMinLevel = Log.minLevel

    @AfterTest
    fun restore() {
        Log.sink = originalSink
        Log.minLevel = originalMinLevel
    }

    private val author = "4f71c67c02e9803b605ee5ad7759a3ff8dd212e4db9fcde0db8f5eeed8e3e3ae"
    private val id = "11".repeat(32)
    private val sig = "00".repeat(64)
    private val malformed = "{not json"

    private fun parsesOf(
        tag: String,
        read: () -> Any?,
    ): Int {
        var count = 0
        Log.minLevel = LogLevel.DEBUG
        Log.sink = LogSink { _, logTag, _, _ -> if (logTag == tag) count++ }
        repeat(3) { assertNull(read()) }
        return count
    }

    @Test
    fun aMalformedCapabilityIsParsedOnce() {
        val event = CapabilityDiscoveryEvent(id, author, 1, arrayOf(arrayOf("d", "x")), malformed, sig)
        assertEquals(1, parsesOf("CapabilityDiscoveryEvent") { event.capability() })
    }

    @Test
    fun aMalformedListingIsParsedOnce() {
        val event = ExtensionListingEvent(id, author, 1, arrayOf(arrayOf("d", "x")), malformed, sig)
        assertEquals(1, parsesOf("ExtensionListingEvent") { event.listing() })
    }

    @Test
    fun aMalformedReleaseIsParsedOnce() {
        val event = ExtensionReleaseEvent(id, author, 1, emptyArray(), malformed, sig)
        assertEquals(1, parsesOf("ExtensionReleaseEvent") { event.release() })
    }

    // Content that isn't a JSON object is never parsed, and stays null on every read.
    @Test
    fun aBodyThatIsNotAnObjectIsNeverParsed() {
        val capability = CapabilityDiscoveryEvent(id, author, 1, arrayOf(arrayOf("d", "x")), "not json", sig)
        assertEquals(0, parsesOf("CapabilityDiscoveryEvent") { capability.capability() })
        val listing = ExtensionListingEvent(id, author, 1, arrayOf(arrayOf("d", "x")), "", sig)
        assertEquals(0, parsesOf("ExtensionListingEvent") { listing.listing() })
        val release = ExtensionReleaseEvent(id, author, 1, emptyArray(), "[]", sig)
        assertEquals(0, parsesOf("ExtensionReleaseEvent") { release.release() })
    }
}
