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

import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEntityKind
import com.vitorpamplona.quartz.concord.cord04Roles.ControlFixtures
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip14Subject.subject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** CORD-03 §2 `view` and `topic`, and §3 titled posts. */
class ConcordChannelFieldsTest {
    private val owner = "0f".repeat(32)

    private fun channel(
        id: String,
        content: String,
    ) = ControlEdition(ControlEntityKind.CHANNEL, id.hexToByteArray(), 1, null, null, content, owner, "r-$id", 0)

    @Test
    fun viewReadsForumVoiceAndChat() {
        assertEquals(ConcordChannelView.FORUM, ConcordChannelFields.viewOf("""{"name":"a","private":false,"view":"forum"}"""))
        assertEquals(ConcordChannelView.VOICE, ConcordChannelFields.viewOf("""{"name":"a","private":false,"view":"voice"}"""))
        assertEquals(ConcordChannelView.CHAT, ConcordChannelFields.viewOf("""{"name":"a","private":false}"""))
        // An unknown view renders as chat (CORD-03 §2).
        assertEquals(ConcordChannelView.CHAT, ConcordChannelFields.viewOf("""{"name":"a","private":false,"view":"stage"}"""))
        assertEquals(ConcordChannelView.CHAT, ConcordChannelFields.viewOf("""{"name":"a","private":false,"view":3}"""))
        // The reserved "voice": true reads as voice only while view is absent.
        assertEquals(ConcordChannelView.VOICE, ConcordChannelFields.viewOf("""{"name":"a","private":false,"voice":true}"""))
        assertEquals(ConcordChannelView.CHAT, ConcordChannelFields.viewOf("""{"name":"a","private":false,"voice":true,"view":"chat"}"""))
    }

    @Test
    fun topicReadsAsAbsentWhenEmptyOrTooLong() {
        assertEquals("Release notes", ConcordChannelFields.topicOf("""{"name":"a","topic":"Release notes"}"""))
        assertNull(ConcordChannelFields.topicOf("""{"name":"a","topic":""}"""))
        assertNull(ConcordChannelFields.topicOf("""{"name":"a","topic":7}"""))
        assertNull(ConcordChannelFields.topicOf("""{"name":"a","topic":"${"x".repeat(1025)}"}"""))
        assertEquals(1024, ConcordChannelFields.topicOf("""{"name":"a","topic":"${"x".repeat(1024)}"}""")?.length)
    }

    @Test
    fun writersKeepEveryOtherField() {
        assertEquals("""{"name":"a","private":false,"custom":{"k":1},"view":"forum"}""", ConcordChannelFields.withView("""{"name":"a","private":false,"custom":{"k":1}}""", ConcordChannelView.FORUM))
        assertEquals("""{"name":"a","topic":"hi"}""", ConcordChannelFields.withTopic("""{"name":"a"}""", " hi "))
        assertEquals("""{"name":"a"}""", ConcordChannelFields.withTopic("""{"name":"a","topic":"old"}""", ""))
        assertNull(ConcordChannelFields.withTopic("""{"name":"a"}""", "x".repeat(1025)))
        assertNull(ConcordChannelFields.withView("not json", ConcordChannelView.CHAT))
    }

    @Test
    fun theFoldCarriesViewAndTopic() {
        val state =
            ControlFixtures.fold(
                listOf(
                    channel("e1".repeat(32), """{"name":"general","private":false}"""),
                    channel("e2".repeat(32), """{"name":"board","private":false,"view":"forum","topic":"Ask here"}"""),
                    channel("e3".repeat(32), """{"name":"lounge","private":false,"voice":true}"""),
                ),
                owner,
            )
        assertEquals(ConcordChannelView.CHAT, state.channels.getValue("e1".repeat(32)).view)
        assertNull(state.channels.getValue("e1".repeat(32)).topic)
        assertEquals(ConcordChannelView.FORUM, state.channels.getValue("e2".repeat(32)).view)
        assertEquals("Ask here", state.channels.getValue("e2".repeat(32)).topic)
        assertEquals(ConcordChannelView.VOICE, state.channels.getValue("e3".repeat(32)).view)
    }

    @Test
    fun aTitledPostCarriesASubject() {
        val channelId = "c1".repeat(32)
        val post = ConcordForum.post(owner, channelId, 0, " Hello ", "The body", 1_800_000_000L, ms = 5)
        assertEquals(9, post.kind)
        assertEquals("The body", post.content)
        assertEquals("Hello", post.subject())
        assertTrue(ConcordForum.isTitledPost(post))
        assertEquals("Hello", ConcordForum.titleOf(post))
        val plain = ChannelChat.message(owner, channelId, 0, "chat", 1_800_000_000L, ms = 5)
        assertFalse(ConcordForum.isTitledPost(plain))
        assertNull(ConcordForum.titleOf(plain))
    }

    @Test
    fun aLongSubjectIsCutForDisplayAndRefusedOnWrite() {
        val channelId = "c1".repeat(32)
        assertFailsWith<IllegalArgumentException> { ConcordForum.post(owner, channelId, 0, "é".repeat(129), "b", 1L) }
        val long = ChannelChat.message(owner, channelId, 0, "b", 1L, arrayOf(arrayOf("subject", "é".repeat(200))), ms = 0)
        assertEquals("é".repeat(128), ConcordForum.titleOf(long))
    }
}
