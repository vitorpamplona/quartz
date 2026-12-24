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
package com.vitorpamplona.quartz.nip68Picture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * A picture's `imeta` tags are parsed once, in a private cache: the deprecated public `iMetas`
 * var it replaces is a shim over [PictureEvent.imetaTags].
 */
class PictureImetaCacheTest {
    private val author = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val url = "https://example.com/a.jpg"
    private val otherUrl = "https://example.com/b.jpg"

    private fun picture() =
        PictureEvent(
            "00".repeat(32),
            author,
            1700000000,
            arrayOf(arrayOf("imeta", "url $url", "m image/jpeg", "alt a cat")),
            "",
            "00".repeat(64),
        )

    @Test
    fun imetaTagsAreParsedOnce() {
        val picture = picture()
        assertEquals(listOf(url), picture.imetaTags().map { it.url })
        assertSame(picture.imetaTags(), picture.imetaTags())
    }

    // Read before imetaTags() ever ran, the deprecated var returns the same data, which is what
    // makes `ReplaceWith("imetaTags()")` a safe rewrite.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedIMetasReturnTheImetaTagsBeforeAnyRead() {
        assertEquals(listOf(url), picture().iMetas?.map { it.url })
    }

    @Test
    @Suppress("DEPRECATION")
    fun deprecatedIMetasReturnTheSameInstanceAfterARead() {
        val picture = picture()
        assertSame(picture.imetaTags(), picture.iMetas)
    }

    // Until 3.0.0 removes the setter, a value set through it still wins, as it did in 2.x.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedSetterStillOverridesTheImetaTags() {
        val picture = picture()
        picture.iMetas = listOf(PictureMeta(otherUrl))
        assertEquals(listOf(otherUrl), picture.imetaTags().map { it.url })

        // Setting null clears the override: the tags are read again.
        picture.iMetas = null
        assertEquals(listOf(url), picture.imetaTags().map { it.url })
    }
}
