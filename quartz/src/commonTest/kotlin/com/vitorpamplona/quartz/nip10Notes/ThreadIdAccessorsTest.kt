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
package com.vitorpamplona.quartz.nip10Notes

import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The id-only accessors answer what the tags they stand for carry, over arbitrary `e`/`a` tags. */
class ThreadIdAccessorsTest {
    private val random = Random(7)
    private val relays = listOf("", "wss://relay.damus.io", "not a relay", "root", "reply")
    private val markers = listOf("", "root", "reply", "mention", "fork", "nonsense")

    private fun hex() = List(64) { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")

    private fun id() = if (random.nextInt(8) == 0) listOf("", "garbage").random(random) else hex()

    private fun address() = if (random.nextInt(8) == 0) "" else "30023:${hex()}:d"

    private fun tag(): Array<String> {
        val name = listOf("e", "e", "e", "E", "a", "A", "p").random(random)
        val parts = mutableListOf(name)
        if (random.nextInt(20) > 0) {
            parts.add(if (name.lowercase() == "a") address() else id())
            if (random.nextBoolean()) parts.add(relays.random(random))
            if (parts.size == 3 && random.nextBoolean()) parts.add(if (random.nextInt(4) == 0) hex() else markers.random(random))
            if (parts.size == 4 && random.nextBoolean()) parts.add(if (random.nextBoolean()) hex() else markers.random(random))
        }
        return parts.toTypedArray()
    }

    private fun tags() = Array(random.nextInt(6)) { tag() }

    @Test
    fun aNotesThreadIdsAreItsTagsIds() {
        repeat(20_000) {
            val note = TextNoteEvent("f".repeat(64), "b".repeat(64), 1L, tags(), "", "0".repeat(128))
            val marked = note.markedRoot()?.eventId
            val reply = note.markedReply()?.eventId
            assertEquals(listOfNotNull(marked, reply), note.markedReplyTos())
            assertEquals(reply ?: marked ?: note.unmarkedReply()?.eventId, note.replyingTo())
            assertEquals(note.root()?.eventId ?: reply ?: note.id, note.threadRootIdOrSelf())
        }
    }

    @Test
    fun aCommentsParentIsTheLastOfItsLists() {
        repeat(20_000) {
            val comment = CommentEvent("f".repeat(64), "b".repeat(64), 1L, tags(), "", "0".repeat(128))
            val replyId = comment.replyEventIds().lastOrNull()
            val rootId = comment.rootEventIds().lastOrNull()
            val replyAddress = comment.replyAddressIds().lastOrNull()
            val rootAddress = comment.rootAddressIds().lastOrNull()
            assertEquals(replyId ?: rootId, comment.replyingTo())
            assertEquals(replyAddress ?: rootAddress, comment.replyingToAddressId())
            assertEquals(replyAddress ?: replyId ?: rootAddress ?: rootId, comment.replyingToAddressOrEvent())
        }
    }
}
