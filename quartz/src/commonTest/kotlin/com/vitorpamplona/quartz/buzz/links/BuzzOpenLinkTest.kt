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
package com.vitorpamplona.quartz.buzz.links

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BuzzOpenLinkTest {
    private val channel = "4f1c2b8e-9a7d-4c3e-8b21-5d6f7a8b9c0d"
    private val msg = "a".repeat(64)
    private val root = "b".repeat(64)

    @Test
    fun channelForm() {
        val link = BuzzOpenLink.parse("https://buzz.example.com/open/channel/$channel")!!
        assertEquals("buzz.example.com", link.host)
        assertEquals("wss://buzz.example.com", link.relayUrl())
        assertEquals(channel, link.channelId)
        assertNull(link.messageId)
    }

    @Test
    fun channelFormWithMessageOnAPlainHttpRelay() {
        val link = BuzzOpenLink.parse("http://127.0.0.1:7850/open/channel/$channel/$msg")!!
        assertEquals("ws://127.0.0.1:7850", link.relayUrl())
        assertEquals(msg, link.messageId)
    }

    @Test
    fun messageForm() {
        val link = BuzzOpenLink.parse("https://h.example/open/message?channel=$channel&id=$msg&thread=$root")!!
        assertEquals(channel, link.channelId)
        assertEquals(msg, link.messageId)
        assertEquals(root, link.threadId)
    }

    @Test
    fun refusesWhatThePageRefuses() {
        // Missing or repeated required fields, unknown keys, bad ids, other forms.
        assertNull(BuzzOpenLink.parse("https://h.example/open/message?channel=$channel"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/message?channel=$channel&id=$msg&id=$msg"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/message?channel=$channel&id=$msg&x=1"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/channel/not-a-uuid"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/channel/$channel/xyz"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/channel/$channel?x=1"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/repo?owner=$msg&d=x"))
        assertNull(BuzzOpenLink.parse("https://h.example/open/dm/new?to=$msg"))
        assertNull(BuzzOpenLink.parse("buzz://channel/$channel"))
        assertNull(BuzzOpenLink.parse("https://h.example/invite/v2.abc"))
    }

    @Test
    fun toUrlIsTheInverseOfParse() {
        val urls =
            listOf(
                "https://buzz.example.com/open/channel/$channel",
                "http://127.0.0.1:7850/open/channel/$channel/$msg",
                "https://h.example/open/message?channel=$channel&id=$msg&thread=$root",
            )
        for (url in urls) assertEquals(url, BuzzOpenLink.parse(url)!!.toUrl())
    }

    @Test
    fun ofARelayUrl() {
        assertEquals("http://buzz.interop-lab.test:7890/open/channel/$channel", BuzzOpenLink.of("ws://buzz.interop-lab.test:7890/", channel)!!.toUrl())
        assertEquals("https://buzz.example.com/open/channel/$channel/$msg", BuzzOpenLink.of("wss://buzz.example.com", channel, msg)!!.toUrl())
        assertNull(BuzzOpenLink.of("https://buzz.example.com", channel))
        assertNull(BuzzOpenLink.of("wss://", channel))
    }
}
