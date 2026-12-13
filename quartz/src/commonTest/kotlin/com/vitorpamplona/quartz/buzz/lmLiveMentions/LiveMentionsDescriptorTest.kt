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
package com.vitorpamplona.quartz.buzz.lmLiveMentions

import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveMentionsDescriptorTest {
    // NIP-LM's own example descriptor.
    private val buzzNip11 =
        """
        {"supported_extensions":["buzz-live-mentions"],"live_mentions":{"version":1,
         "marker":{"tag":"t","value":"buzz:mentions"},"kinds":[9,40003,40007,46010],
         "max_p_values":256,"max_subscriptions_per_connection":4,"max_history_limit":200}}
        """.trimIndent()

    @Test
    fun readsTheDescriptor() {
        val d = assertNotNull(LiveMentionsDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11)))
        assertEquals(listOf(9, 40003, 40007, 46010), d.kinds)
        assertEquals(256, d.maxPValues)
        assertEquals(4, d.maxSubscriptionsPerConnection)
        assertEquals(200, d.maxHistoryLimit)
    }

    @Test
    fun absentWithoutTheExtensionOrForAnotherVersionOrMarker() {
        assertNull(LiveMentionsDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"buzz-live-mentions\"", "\"other\""))))
        assertNull(LiveMentionsDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"version\":1", "\"version\":2"))))
        assertNull(LiveMentionsDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("buzz:mentions", "x"))))
        assertNull(LiveMentionsDescriptor.from(null))
    }

    @Test
    fun theMarkedFilter() {
        val d = assertNotNull(LiveMentionsDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11)))
        val f = d.filter(listOf("a".repeat(64)), kinds = listOf(9, 1), since = 10, limit = 500)
        assertEquals(listOf(9), f.kinds)
        assertEquals(listOf("buzz:mentions"), f.tags?.get("t"))
        assertEquals(listOf("a".repeat(64)), f.tags?.get("p"))
        assertEquals(200, f.limit)
        assertEquals(10L, f.since)
        assertNull(f.tags?.get("h"))
        assertTrue(LiveMentionsDescriptor.isMarked(f))
        assertFalse(LiveMentionsDescriptor.isMarked(d.historyFilter(listOf("a".repeat(64)))))
        assertTrue(f.toJson().contains("\"#t\":[\"buzz:mentions\"]"))
        assertFailsWith<IllegalArgumentException> { d.filter(emptyList()) }
        assertFailsWith<IllegalArgumentException> { d.filter(listOf("a".repeat(64)), kinds = listOf(1)) }
    }
}
