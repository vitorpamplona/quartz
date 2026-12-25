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
package com.vitorpamplona.quartz.nip65RelayList

import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AdvertisedRelayListMemoTest {
    private fun list(vararg tags: Array<String>) = AdvertisedRelayListEvent("0".repeat(64), "1".repeat(64), 1L, arrayOf(*tags), "", "")

    @Test
    fun memoizedReadsMatchAFreshParseAndAreKept() {
        val event = list(arrayOf("r", "wss://a.com", "read"), arrayOf("r", "wss://b.com", "write"), arrayOf("r", "wss://c.com"), arrayOf("p", "x"))
        val write = event.allWriteRelaysNorm()
        val read = event.allReadRelaysNorm()
        assertEquals(event.tags.mapNotNull(AdvertisedRelayInfo::parseWriteNormUnfiltered), write)
        assertEquals(event.tags.mapNotNull(AdvertisedRelayInfo::parseReadNormUnfiltered), read)
        assertSame(write, event.allWriteRelaysNorm())
        assertSame(read, event.allReadRelaysNorm())
    }

    @Test
    fun anEmptyResultStaysNull() {
        val event = list(arrayOf("r", "wss://a.com", "read"))
        assertNull(event.allWriteRelaysNorm())
        assertNull(event.allWriteRelaysNorm())
        assertEquals(1, event.allReadRelaysNorm()?.size)
    }
}
