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
package com.vitorpamplona.quartz.nip71Video

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * A video's `imeta` tags are parsed once, in a private cache: the deprecated public `iMetas`
 * var of [RegularVideoEvent] and [AddressableVideoEvent] is a shim over `imetaTags()`.
 */
class VideoImetaCacheTest {
    private val author = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val id = "00".repeat(32)
    private val sig = "00".repeat(64)
    private val url = "https://example.com/v.mp4"
    private val otherUrl = "https://example.com/w.mp4"
    private val imeta = arrayOf("imeta", "url $url", "m video/mp4")

    private fun regular() = VideoNormalEvent(id, author, 1700000000, arrayOf(imeta), "", sig)

    private fun short() = VideoShortEvent(id, author, 1700000000, arrayOf(imeta), "", sig)

    private fun addressable() = AddressableNormalVideoEvent(id, author, 1700000000, arrayOf(arrayOf("d", "v"), imeta), "", sig)

    private fun addressableShort() = AddressableShortVideoEvent(id, author, 1700000000, arrayOf(arrayOf("d", "v"), imeta), "", sig)

    @Test
    fun imetaTagsAreParsedOnce() {
        listOf(regular(), short(), addressable(), addressableShort()).forEach { video ->
            assertEquals(listOf(url), video.imetaTags().map { it.url })
            assertSame(video.imetaTags(), video.imetaTags())
        }
    }

    // Read before imetaTags() ever ran, the deprecated var returns the same data, which is what
    // makes `ReplaceWith("imetaTags()")` a safe rewrite.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedIMetasReturnTheImetaTagsBeforeAnyRead() {
        assertEquals(listOf(url), regular().iMetas?.map { it.url })
        assertEquals(listOf(url), short().iMetas?.map { it.url })
        assertEquals(listOf(url), addressable().iMetas?.map { it.url })
        assertEquals(listOf(url), addressableShort().iMetas?.map { it.url })
    }

    @Test
    @Suppress("DEPRECATION")
    fun deprecatedIMetasReturnTheSameInstanceAfterARead() {
        val regular = regular()
        assertSame(regular.imetaTags(), regular.iMetas)
        val addressable = addressable()
        assertSame(addressable.imetaTags(), addressable.iMetas)
    }

    // Until 3.0.0 removes the setter, a value set through it still wins, as it did in 2.x.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedSetterStillOverridesTheImetaTags() {
        val regular = regular()
        regular.iMetas = listOf(VideoMeta(otherUrl))
        assertEquals(listOf(otherUrl), regular.imetaTags().map { it.url })

        val addressable = addressable()
        addressable.iMetas = listOf(VideoMeta(otherUrl))
        assertEquals(listOf(otherUrl), addressable.imetaTags().map { it.url })

        // Setting null clears the override: the tags are read again.
        addressable.iMetas = null
        assertEquals(listOf(url), addressable.imetaTags().map { it.url })
    }
}
