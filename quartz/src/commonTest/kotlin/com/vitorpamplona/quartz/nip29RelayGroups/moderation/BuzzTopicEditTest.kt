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
package com.vitorpamplona.quartz.nip29RelayGroups.moderation

import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Buzz's channel topic on the 39000 and the 9002, and an edit that carries only what changed. */
class BuzzTopicEditTest {
    private val group = "4f1c2b8e-9a7d-4c3e-8b21-5d6f7a8b9c0d"

    private fun metadata(vararg tags: Array<String>) = GroupMetadataEvent("00".repeat(32), "11".repeat(32), 1L, arrayOf(arrayOf("d", group)) + tags, "", "")

    private fun edit(
        current: GroupMetadataEvent?,
        name: String? = "lab",
        about: String? = "a lab",
        topic: String? = null,
        unlisted: Boolean? = null,
        onlyChanges: Boolean = true,
    ) = GroupEditMetadataEvent.buildEdit(
        group,
        currentMetadata = current,
        isBuzz = true,
        name = name,
        about = about,
        picture = null,
        banner = null,
        status = emptySet(),
        hashtags = emptyList(),
        geohashes = emptyList(),
        parent = null,
        children = emptyList(),
        buzzLabels = null,
        createdAt = 10L,
        topic = topic,
        buzzUnlisted = unlisted,
        onlyChanges = onlyChanges,
    )

    @Test
    fun the39000ReadsItsTopic() {
        assertEquals("walk topic set by BZ1", metadata(arrayOf("topic", "walk topic set by BZ1")).buzzTopic())
        assertNull(metadata().buzzTopic())
        assertNull(metadata(arrayOf("topic", "")).buzzTopic())
    }

    @Test
    fun aTopicRidesTheEdit() {
        val template = GroupEditMetadataEvent.build(group, topic = "Composer work")
        assertEquals(listOf("topic", "Composer work"), template.tags.first { it[0] == "topic" }.toList())
        val cleared = GroupEditMetadataEvent.build(group, topic = "")
        assertEquals(listOf("topic", ""), cleared.tags.first { it[0] == "topic" }.toList())
        assertTrue(GroupEditMetadataEvent.build(group).tags.none { it[0] == "topic" }, "no topic leaves it as is")
    }

    @Test
    fun onlyChangesLeavesOutWhatTheChannelAlreadySays() {
        val current = metadata(arrayOf("name", "lab"), arrayOf("about", "a lab"), arrayOf("topic", "old"))
        val renamed = edit(current, name = "lab-2", topic = "old")
        assertEquals(listOf("h", "name"), renamed.tags.map { it[0] }, "unchanged about, visibility and topic are dropped")
        val retopic = edit(current, topic = "new")
        assertEquals(listOf("h", "topic"), retopic.tags.map { it[0] })
        assertTrue(GroupEditMetadataEvent.changesNothingOnBuzz(edit(current, topic = "old")))
        assertFalse(GroupEditMetadataEvent.changesNothingOnBuzz(retopic))
        // Clearing a set topic is a change; clearing an absent one is not.
        assertEquals(listOf("topic", ""), edit(current, topic = "").tags.first { it[0] == "topic" }.toList())
        assertTrue(GroupEditMetadataEvent.changesNothingOnBuzz(edit(metadata(arrayOf("name", "lab"), arrayOf("about", "a lab")), topic = "")))
    }

    @Test
    fun onlyChangesComparesUnlisted() {
        val listed = metadata(arrayOf("name", "lab"), arrayOf("about", "a lab"))
        assertTrue(GroupEditMetadataEvent.changesNothingOnBuzz(edit(listed, unlisted = false)))
        assertEquals(listOf("unlisted", "true"), edit(listed, unlisted = true).tags.first { it[0] == "unlisted" }.toList())
    }

    @Test
    fun withoutOnlyChangesEverythingRides() {
        val current = metadata(arrayOf("name", "lab"), arrayOf("about", "a lab"))
        val full = edit(current, onlyChanges = false)
        assertTrue(full.tags.any { it[0] == "name" } && full.tags.any { it[0] == "visibility" })
        // Against no current metadata, nothing is unchanged.
        assertTrue(edit(null).tags.any { it[0] == "visibility" })
    }
}
