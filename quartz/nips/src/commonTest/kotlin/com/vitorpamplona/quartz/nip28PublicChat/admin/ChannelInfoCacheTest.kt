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
package com.vitorpamplona.quartz.nip28PublicChat.admin

import com.vitorpamplona.quartz.nip28PublicChat.base.ChannelDataNorm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Kind 40 and 41 parse their channel data from `content` once, in a private cache: the
 * deprecated public `cache` var they replace is a shim over [ChannelCreateEvent.channelInfo]
 * and [ChannelMetadataEvent.channelInfo].
 */
class ChannelInfoCacheTest {
    private val author = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val channelId = "b1791d7fc9ae3d38966568c257ffb3a02cbf8394cdb4805bc70f64fc3c0b6879"
    private val id = "00".repeat(32)
    private val sig = "00".repeat(64)
    private val content = """{"name":"Quartz","about":"Nostr for KMP","picture":"https://example.com/p.png"}"""
    private val expected = ChannelDataNorm("Quartz", "Nostr for KMP", "https://example.com/p.png")
    private val other = ChannelDataNorm("Other")

    private fun create() = ChannelCreateEvent(id, author, 1700000000, emptyArray(), content, sig)

    private fun metadata() = ChannelMetadataEvent(id, author, 1700000000, arrayOf(arrayOf("e", channelId, "", "root")), content, sig)

    @Test
    fun channelInfoIsParsedOnce() {
        val create = create()
        assertEquals(expected, create.channelInfo())
        assertSame(create.channelInfo(), create.channelInfo())

        val metadata = metadata()
        assertEquals(expected, metadata.channelInfo())
        assertSame(metadata.channelInfo(), metadata.channelInfo())
    }

    // Read before channelInfo() ever ran, the deprecated var returns the same data, which is
    // what makes `ReplaceWith("channelInfo()")` a safe rewrite.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedCacheReturnsTheChannelInfoBeforeAnyRead() {
        assertEquals(expected, create().cache)
        assertEquals(expected, metadata().cache)
    }

    @Test
    @Suppress("DEPRECATION")
    fun deprecatedCacheReturnsTheSameInstanceAfterARead() {
        val create = create()
        assertSame(create.channelInfo(), create.cache)
        val metadata = metadata()
        assertSame(metadata.channelInfo(), metadata.cache)
    }

    // Until 3.0.0 removes the setter, a value set through it still wins, as it did in 2.x.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedSetterStillOverridesTheChannelInfo() {
        val create = create()
        create.cache = other
        assertEquals(other, create.channelInfo())

        val metadata = metadata()
        metadata.cache = other
        assertEquals(other, metadata.channelInfo())

        // Setting null clears the override: the data comes from content again.
        metadata.cache = null
        assertEquals(expected, metadata.channelInfo())
    }
}
