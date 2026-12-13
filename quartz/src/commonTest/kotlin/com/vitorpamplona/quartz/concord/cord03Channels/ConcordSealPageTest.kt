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
package com.vitorpamplona.quartz.concord.cord03Channels

import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.concord.envelope.ConcordStreamEnvelope
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Kind-3321 seal pages (CORD-03 §1, examples.md §5.4): content, pagination, and the wrap a reader fetches by id. */
class ConcordSealPageTest {
    private val channel = ByteArray(32) { 2 }.toHexKey()
    private val id1 = "11".repeat(32)
    private val id2 = "22".repeat(32)

    @Test
    fun contentRoundTripsInTheSpecsShape() {
        val page = ConcordSealPage(listOf(id1, id2), 1_722_100_000_000, 1_722_799_990_000, ConcordSealPage.Link("33".repeat(32), 2))
        val json = page.toJson()
        assertEquals("""{"ids":"$id1$id2","range":[1722100000000,1722799990000],"next":["${"33".repeat(32)}",2]}""", json)
        assertEquals(page, ConcordSealPage.parse(json))
        assertNull(ConcordSealPage.parse("""{"ids":"","range":[1,1],"next":null}""")!!.next)
    }

    @Test
    fun refusesAPageThatIsntWhole() {
        assertNull(ConcordSealPage.parse("""{"ids":"${id1}ab","range":[1,2],"next":null}"""), "ids in 64-hex runs")
        assertNull(ConcordSealPage.parse("""{"ids":"${"zz".repeat(32)}","range":[1,2],"next":null}"""))
        assertNull(ConcordSealPage.parse("""{"ids":"$id1","range":[3,2],"next":null}"""), "range out of order")
        assertNull(ConcordSealPage.parse("""{"ids":"$id1","range":[1],"next":null}"""))
        assertNull(ConcordSealPage.parse("""{"ids":"$id1","range":[1,2]}"""), "next is required, null or a link")
        assertNull(ConcordSealPage.parse("""{"ids":"$id1","range":[1,2],"next":["$id2"]}"""))
        assertNull(ConcordSealPage.parse("""{"ids":"$id1","range":[1.5,2],"next":null}"""))
        assertNull(ConcordSealPage.parse("""{"ids":"${id1.repeat(301)}","range":[1,2],"next":null}"""), "at most 300 ids")
        assertNotNull(ConcordSealPage.parse("""{"ids":"${id1.repeat(300)}","range":[1,2],"next":null}"""))
    }

    @Test
    fun paginatesNewestFirstOnePlaneAPage() {
        val entries = (0 until 650).map { i -> Triple(i.toString(16).padStart(64, '0'), 1000L + i, if (i < 640) "a" else "b") }
        val pages = ConcordSealPage.paginate(entries + entries.first())
        assertEquals(listOf("b", "a", "a", "a"), pages.map { it.second })
        assertEquals(listOf(10, 300, 300, 40), pages.map { it.first.ids.size })
        assertEquals(1649L, pages[0].first.newestMs)
        assertEquals(1640L, pages[0].first.oldestMs)
        assertEquals(1000L, pages.last().first.oldestMs)
        assertEquals(650, pages.sumOf { it.first.ids.size }, "each id once")
    }

    @Test
    fun aPageRidesItsPlaneAndOpensOnlyAsNamed() =
        runTest {
            val root = ByteArray(32) { 9 }
            val plane = ConcordKeyDerivation.groupKey("concord/channel", root, ByteArray(32) { 2 }, 2)
            val until = 1_722_800_600_000L
            val page = ConcordSealPage(listOf(id1, id2), 1_722_100_000_000, 1_722_799_990_000, null)
            val wrap = ConcordSealPage.wrap(page, channel, 2, plane, until - 1)
            assertEquals(plane.publicKeyHex, wrap.pubKey)
            assertEquals((until - 1) / 1000, wrap.createdAt)
            assertEquals(page, ConcordSealPage.open(wrap, wrap.id, channel, 2, plane.publicKeyHex, plane.conversationKey))
            val rumor = ConcordStreamEnvelope.open(wrap, plane).rumor
            assertIs<ConcordSealPageEvent>(rumor)
            assertEquals(plane.publicKeyHex, rumor.pubKey)
            assertEquals(999L, ChannelChat.orderingMs(rumor)!! % 1000)
            assertTrue(wrap.tags.any { it[0] == "p" && it[1] != plane.publicKeyHex }, "its p is a throwaway key")

            assertNull(ConcordSealPage.open(wrap, id1, channel, 2, plane.publicKeyHex, plane.conversationKey), "not the id named")
            assertNull(ConcordSealPage.open(wrap, wrap.id, channel, 3, plane.publicKeyHex, plane.conversationKey), "another read epoch")
            assertNull(ConcordSealPage.open(wrap, wrap.id, "44".repeat(32), 2, plane.publicKeyHex, plane.conversationKey), "another Channel")
            val other = ConcordKeyDerivation.groupKey("concord/channel", root, ByteArray(32) { 2 }, 3)
            assertNull(ConcordSealPage.open(wrap, wrap.id, channel, 2, other.publicKeyHex, other.conversationKey), "another plane")
        }
}
