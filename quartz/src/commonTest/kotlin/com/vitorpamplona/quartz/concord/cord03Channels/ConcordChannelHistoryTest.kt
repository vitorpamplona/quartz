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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A Public Channel's published `history` (CORD-03 §2): parsing, the plane each secret names, merging. */
class ConcordChannelHistoryTest {
    private val root = ByteArray(32) { 7 }
    private val channel = ByteArray(32) { 2 }

    private fun plane(epoch: Long) = ConcordHistoryPlane(epoch, ConcordKeyDerivation.groupKey("concord/channel", root, channel, epoch))

    @Test
    fun aSecretNamesExactlyItsPlane() {
        val p = plane(3)
        val named = assertNotNull(ConcordChannelHistory.planeOf(p.key.secretKey))
        assertEquals(p.key.publicKeyHex, named.publicKeyHex)
        assertTrue(p.key.conversationKey.contentEquals(named.conversationKey), "the same conversation key opens it")
        assertNull(ConcordChannelHistory.planeOf(ByteArray(32)), "zero is no secret key")
        assertNull(ConcordChannelHistory.planeOf(ByteArray(32) { -1 }), "past the group order")
    }

    @Test
    fun readsTheFieldSkippingWhatNamesNothing() {
        val a = plane(1)
        val b = plane(2)
        val content =
            """{"name":"rules","private":false,"history":[
              [1,"${a.key.secretKey.toHexKey()}"],
              [2,"${b.key.secretKey.toHexKey()}"],
              [1,"${a.key.secretKey.toHexKey()}"],
              [9007199254740992,"${b.key.secretKey.toHexKey()}"],
              ["3","${b.key.secretKey.toHexKey()}"],
              [4,"${"00".repeat(32)}"],
              [5,"abc"],
              [6]
            ]}"""
        val read = ConcordChannelHistory.parse(content)
        assertEquals(listOf(a, b), read)
        assertEquals(emptyList(), ConcordChannelHistory.parse("""{"name":"x","private":false}"""))
        assertEquals(emptyList(), ConcordChannelHistory.parse("""{"name":"x","private":false,"history":"nope"}"""))
    }

    @Test
    fun mergesEachPlaneOnceOldestDroppedPastTheCap() {
        val held = listOf(plane(2), plane(5))
        val merged = assertNotNull(ConcordChannelHistory.merged(held, listOf(plane(1), plane(5))))
        assertEquals(listOf(1L, 2L, 5L), merged.map { it.epoch })
        assertNull(ConcordChannelHistory.merged(held, listOf(plane(2))), "nothing new")

        val full = (10L until 10L + ConcordChannelHistory.MAX).map(::plane)
        assertNull(ConcordChannelHistory.merged(full, listOf(plane(1))), "older than all a full list keeps")
        val grown = assertNotNull(ConcordChannelHistory.merged(full, listOf(plane(500))))
        assertEquals(ConcordChannelHistory.MAX, grown.size)
        assertEquals(11L, grown.first().epoch)
    }

    @Test
    fun publishesBesideEveryOtherField() {
        val base = Json.parseToJsonElement("""{"name":"rules","private":false,"view":"forum","custom":{"x":1}}""") as JsonObject
        val out = assertNotNull(ConcordChannelHistory.withHistory(base, listOf(plane(4))))
        assertEquals(JsonPrimitive("forum"), out["view"])
        assertEquals("""[4,"${plane(4).key.secretKey.toHexKey()}"]""", out["history"]!!.jsonArray.single().toString())
        assertEquals(listOf(plane(4)), ConcordChannelHistory.parse(out.toString()))
        assertNull(ConcordChannelHistory.withHistory(out, listOf(plane(4))))
    }
}
