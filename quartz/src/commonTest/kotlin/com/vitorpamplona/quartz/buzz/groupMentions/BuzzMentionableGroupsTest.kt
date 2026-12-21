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
package com.vitorpamplona.quartz.buzz.groupMentions

import com.vitorpamplona.quartz.buzz.workspace.BuzzChannelLabels
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip01Core.tags.geohash.hasGeohashes
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Buzz mentionable groups (buzz #10472, #10470): handles, the mentionable flag and `g` mentions. */
class BuzzMentionableGroupsTest {
    private val creator = "11".repeat(32)
    private val groupId = "3f2a7b1c-0d4e-4f5a-8b6c-9d0e1f2a3b4c"

    private fun metadata(vararg tags: Array<String>): GroupMetadataEvent = EventFactory.create("00".repeat(32), "aa".repeat(32), 100, GroupMetadataEvent.KIND, arrayOf(arrayOf("d", groupId), *tags), "", "22".repeat(64)) as GroupMetadataEvent

    @Test
    fun aMentionableGroupsSnapshotAsTheRelayWritesIt() {
        // crates/buzz-db/src/store/channel.rs group_metadata_tags: the bare flag and the handle before
        // `restricted`, the type and labels before `P`, the discovery `t` after it.
        val event =
            metadata(
                arrayOf("name", "Design"),
                arrayOf("public"),
                arrayOf("admin_adds"),
                arrayOf("mentionable"),
                arrayOf("handle", "design"),
                arrayOf("restricted"),
                arrayOf("closed"),
                arrayOf("t", "group"),
                arrayOf("t", "reviews"),
                arrayOf("P", creator),
                arrayOf("t", "mentionable"),
            )
        assertTrue(event.isBuzzGroup())
        assertEquals("design", event.buzzGroupHandle())
        assertTrue(event.isBuzzMentionableGroup())
        assertTrue(event.buzzAdminAdds())
        // The discovery tag after P is no label, so an edit never echoes it back as one.
        assertEquals(listOf("reviews"), BuzzChannelLabels.of(event))
    }

    @Test
    fun aStreamsMentionableLabelIsNotAMentionableGroup() {
        val stream = metadata(arrayOf("mentionable"), arrayOf("handle", "x"), arrayOf("t", "stream"), arrayOf("t", "mentionable"), arrayOf("P", creator))
        assertFalse(stream.isBuzzMentionableGroup())
        assertNull(stream.buzzGroupHandle())
        assertEquals(listOf("mentionable"), BuzzChannelLabels.of(stream))
        // A group that stopped being mentionable keeps its handle and loses the flag.
        val off = metadata(arrayOf("handle", "design"), arrayOf("t", "group"), arrayOf("P", creator))
        assertFalse(off.isBuzzMentionableGroup())
        assertEquals("design", off.buzzGroupHandle())
    }

    @Test
    fun handlesAreLowercaseLettersDigitsAndDashes() {
        assertTrue(BuzzGroupHandleTag.isValid("design-2"))
        assertTrue(BuzzGroupHandleTag.isValid("a".repeat(64)))
        listOf("", "Design", "has space", "under_score", "@design", "a".repeat(65)).forEach {
            assertFalse(BuzzGroupHandleTag.isValid(it), it)
        }
        assertEquals("design", BuzzGroupHandleTag.normalize("@Design"))
        assertNull(BuzzGroupHandleTag.normalize("@"))
        assertNull(BuzzGroupHandleTag.normalize("no spaces"))
        assertEquals(true, BuzzMentionableTag.parseValue(BuzzMentionableTag.assemble(true)))
        assertNull(BuzzMentionableTag.parseValue(arrayOf("mentionable", "yes")))
    }

    @Test
    fun aGroupMentionIsNoGeohash() {
        val tags = arrayOf(arrayOf("h", groupId), arrayOf("g", groupId))
        assertEquals(listOf(groupId), BuzzGroupMentionTag.groupIds(tags))
        assertNull(GeoHashTag.parse(arrayOf("g", groupId)))
        assertNull(tags.getGeoHash())
        assertFalse(tags.hasGeohashes())
        // A real geohash is still one, in either case, and never a group mention.
        assertEquals("u4pruydqqvj", GeoHashTag.parse(arrayOf("g", "u4pruydqqvj")))
        assertEquals("9Q8YY", GeoHashTag.parse(arrayOf("g", "9Q8YY")))
        assertNull(BuzzGroupMentionTag.parse(arrayOf("g", "u4pruydqqvj")))
        assertFailsWith<IllegalArgumentException> { BuzzGroupMentionTag.assemble("design") }
    }

    @Test
    fun theTextShowsEveryMentionedGroup() {
        // crates/buzz-cli/src/commands/messages/group_mentions.rs adds_only_the_handles_the_text_lacks,
        // without its code-span cases.
        val handles = listOf("design", "ops")
        assertEquals("hi @Design! @ops", BuzzGroupMentionTag.withHandles("hi @Design!", handles))
        assertEquals("@design thanks; @design again @ops", BuzzGroupMentionTag.withHandles("@design thanks; @design again", handles))
        assertEquals("@design @ops", BuzzGroupMentionTag.withHandles("", handles))
        assertEquals("ping\n@design @ops", BuzzGroupMentionTag.withHandles("ping\n", handles))
        // A longer handle and an email are not mentions.
        assertEquals("@design-team a@ops @design @ops", BuzzGroupMentionTag.withHandles("@design-team a@ops", handles))
    }
}
