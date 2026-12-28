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
package com.vitorpamplona.quartz.nipB7Blossom

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlossomServerUrlTest {
    private val sha256 = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"
    private val pubkey = "a8f3721a0dc1b4d5c12f4cc7c54ae14071eb9c1b4f9b2cf0d4ab22c0e9f0c7e0"

    @Test
    fun buildsEndpointPaths() {
        assertEquals("https://cdn.example.com/upload", BlossomServerUrl.upload("https://cdn.example.com"))
        assertEquals("https://cdn.example.com/mirror", BlossomServerUrl.mirror("https://cdn.example.com"))
        assertEquals("https://cdn.example.com/media", BlossomServerUrl.media("https://cdn.example.com"))
        assertEquals("https://cdn.example.com/report", BlossomServerUrl.report("https://cdn.example.com"))
        assertEquals("https://cdn.example.com/list/$pubkey", BlossomServerUrl.list("https://cdn.example.com", pubkey))
    }

    @Test
    fun collapsesTrailingSlash() {
        assertEquals("https://cdn.example.com/upload", BlossomServerUrl.upload("https://cdn.example.com/"))
        assertEquals("https://cdn.example.com/mirror", BlossomServerUrl.mirror("https://cdn.example.com/"))
        assertEquals("https://cdn.example.com/list/$pubkey", BlossomServerUrl.list("https://cdn.example.com/", pubkey))
    }

    @Test
    fun buildsBlobUrlWithOptionalExtension() {
        assertEquals("https://cdn.example.com/$sha256", BlossomServerUrl.blob("https://cdn.example.com", sha256))
        assertEquals("https://cdn.example.com/$sha256.png", BlossomServerUrl.blob("https://cdn.example.com", sha256, "png"))
    }

    @Test
    fun extractsLowercaseBareDomainForServerScope() {
        assertEquals("cdn.example.com", BlossomServerUrl.domain("https://cdn.example.com"))
        assertEquals("cdn.example.com", BlossomServerUrl.domain("https://CDN.Example.com/"))
        assertEquals("cdn.example.com", BlossomServerUrl.domain("https://cdn.example.com:8443/upload"))
        assertEquals("blossom.band", BlossomServerUrl.domain("https://blossom.band"))
    }

    @Test
    fun normalizesWhatAPersonTypes() {
        val expected =
            mapOf(
                "cdn.example.com" to "https://cdn.example.com",
                " Cdn.Example.com/ " to "https://cdn.example.com",
                "cdn.example.com:8443/blobs/" to "https://cdn.example.com:8443/blobs",
                "https://CDN.example.com/Path" to "https://cdn.example.com/Path",
                "HTTP://cdn.example.com" to "http://cdn.example.com",
                "wss://relay.example.com" to "https://relay.example.com",
                "ws://relay.example.com/" to "http://relay.example.com",
                "localhost:3000" to "http://localhost:3000",
                "127.0.0.1:3000" to "http://127.0.0.1:3000",
                "[::1]:3000" to "http://[::1]:3000",
                "https://localhost" to "https://localhost",
                "http://nas" to "http://nas",
                "192.168.1.5:3000" to "https://192.168.1.5:3000",
            )
        for ((raw, url) in expected) assertEquals(url, BlossomServerUrl.normalizeOrNull(raw), raw)
    }

    @Test
    fun refusesWhatIsNotAnHttpServer() {
        for (raw in listOf(
            "",
            "  ",
            "nas",
            "ftp://cdn.example.com",
            "://cdn.example.com",
            "https://",
            "https:///path",
            "mailto:a@example.com",
            "https://user:pass@cdn.example.com",
            "https://cdn.example.com?x=1",
            "https://cdn.example.com#top",
            "cdn.example.com:99999",
            "cdn.example.com:",
            "cdn.example.com:80x",
            "cdn..example.com",
            "cdn.example.com, other.example.com",
            "[::1",
        )) {
            assertNull(BlossomServerUrl.normalizeOrNull(raw), raw)
        }
    }
}
