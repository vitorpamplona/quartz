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
package com.vitorpamplona.quartz.buzz.workspace

import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchivedIdentitiesListEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.buzzMembersWithRole
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.CreateGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.buzzAdminAdds
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.buzzUnlisted
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzAdminAddsTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzChannelTypeTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzUnlistedTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Buzz channel features of buzz `52cbc611` → `5414efb6`: the write-only `writer` role
 * (`199778f42`), admin-only adds (`d87e13874`), groups (`59af4a0e8`, `0e10182fd`) and NIP-IA
 * replacements on the 13535 list (`03b60a205`). Tag shapes are the ones upstream's
 * `group_state_identity_tags` / `emit_group_discovery_events` and NOSTR.md write.
 */
class BuzzChannelFeaturesTest {
    private val gid = "11111111-1111-4111-8111-111111111111"
    private val relay = "aa".repeat(32)
    private val alice = "01".repeat(32)
    private val bob = "02".repeat(32)
    private val carol = "03".repeat(32)

    private fun metadata(vararg tags: Array<String>) = EventFactory.create("00".repeat(32), relay, 100, GroupMetadataEvent.KIND, arrayOf(arrayOf("d", gid), *tags), "", "22".repeat(64)) as GroupMetadataEvent

    private fun members(vararg tags: Array<String>) = EventFactory.create("00".repeat(32), relay, 100, GroupMembersEvent.KIND, arrayOf(arrayOf("d", gid), *tags), "", "22".repeat(64)) as GroupMembersEvent

    @Test
    fun writerIsARoleBuzzParses() {
        assertTrue(BUZZ_ROLE_WRITER in BUZZ_ROLES)
        assertEquals(BUZZ_ROLE_WRITER, buzzRoleFor(listOf("writer")))
        // A stronger role in the same list still wins.
        assertEquals(BUZZ_ROLE_ADMIN, buzzRoleFor(listOf("writer", "admin")))
    }

    @Test
    fun writersAndGuestsComeFromThe39002Role() {
        val m =
            members(
                arrayOf("t", "stream"),
                arrayOf("P", alice),
                arrayOf("p", alice, "", "owner"),
                arrayOf("p", bob, "", "writer"),
                arrayOf("p", carol, "", "guest"),
            )
        assertEquals(setOf(bob), m.buzzWriters())
        assertEquals(setOf(carol), m.buzzGuests())
        assertEquals(setOf(alice), m.tags.buzzMembersWithRole("owner"))
    }

    @Test
    fun adminAddsIsABareFlagOnThe39000() {
        // NIP-CL: `["admin_adds"]` beside NIP-29 restricted + closed while it is on.
        val on = metadata(arrayOf("t", "stream"), arrayOf("P", alice), arrayOf("name", "ops"), arrayOf("public"), arrayOf("restricted"), arrayOf("closed"), arrayOf("admin_adds"))
        assertTrue(on.buzzAdminAdds())
        assertFalse(metadata(arrayOf("t", "stream"), arrayOf("public")).buzzAdminAdds())
        // A valued tag on a 39000 is read the same; "false" is not the flag.
        assertTrue(metadata(arrayOf("admin_adds", "true")).buzzAdminAdds())
        assertFalse(metadata(arrayOf("admin_adds", "false")).buzzAdminAdds())
    }

    @Test
    fun adminAddsOnACreateAndAnEdit() {
        val create: EventTemplate<CreateGroupEvent> =
            CreateGroupEvent.build(gid, name = "ops", visibility = "open", channelType = "stream") { buzzAdminAdds(true) }
        assertTrue(create.tags.any { it.toList() == listOf("admin_adds", "true") })
        assertEquals(true, BuzzAdminAddsTag.parseValue(arrayOf("admin_adds", "true")))
        assertEquals(false, BuzzAdminAddsTag.parseValue(arrayOf("admin_adds", "false")))
        assertNull(BuzzAdminAddsTag.parseValue(arrayOf("admin_adds", "yes")))
        assertEquals("buzz-admin-adds", BuzzAdminAddsTag.NIP11_EXTENSION)
    }

    @Test
    fun unlistedIsABareFlagOnThe39000AndAValueOnACreate() {
        assertTrue(metadata(arrayOf("t", "stream"), arrayOf("public"), arrayOf("unlisted")).buzzUnlisted())
        assertFalse(metadata(arrayOf("t", "stream"), arrayOf("public")).buzzUnlisted())
        assertFalse(metadata(arrayOf("unlisted", "false")).buzzUnlisted())
        val create: EventTemplate<CreateGroupEvent> =
            CreateGroupEvent.build(gid, name = "notes", visibility = "open", channelType = "stream") { buzzUnlisted(true) }
        assertTrue(create.tags.any { it.contentEquals(arrayOf("unlisted", "true")) })
        assertEquals(true, BuzzUnlistedTag.parseValue(arrayOf("unlisted", "true")))
        assertEquals(false, BuzzUnlistedTag.parseValue(arrayOf("unlisted", "false")))
        assertNull(BuzzUnlistedTag.parseValue(arrayOf("unlisted", "1")))
        assertEquals("buzz-unlisted-channels", BuzzUnlistedTag.NIP11_EXTENSION)
    }

    @Test
    fun groupAndSystemAreChannelTypesAndReservedLabels() {
        val group = metadata(arrayOf("t", "group"), arrayOf("t", "design"), arrayOf("P", alice), arrayOf("admin_adds"))
        assertEquals(BUZZ_CHANNEL_TYPE_GROUP, group.buzzChannelType())
        assertTrue(group.isBuzzGroup())
        assertEquals(listOf("design"), group.buzzChannelLabels())
        assertEquals("system", metadata(arrayOf("t", "system")).buzzChannelType())
        assertTrue(BuzzChannelTypeTag.GROUP in BuzzChannelTypeTag.TYPES && BuzzChannelTypeTag.SYSTEM in BuzzChannelTypeTag.TYPES)
        // RESERVED_CHANNEL_LABELS gained "group".
        assertFalse(BuzzChannelLabels.isValid("group"))
        assertFalse(metadata(arrayOf("t", "stream")).isBuzzGroup())
    }

    @Test
    fun theArchiveListCarriesReplacements() {
        val old = "0a".repeat(32)
        val new = "0b".repeat(32)
        val other = "0c".repeat(32)
        val ev =
            EventFactory.create(
                "00".repeat(32),
                relay,
                100,
                ArchivedIdentitiesListEvent.KIND,
                arrayOf(
                    arrayOf("-"),
                    arrayOf("p", old, new),
                    arrayOf("p", other),
                    // Invalid third values are ignored; the key stays archived.
                    arrayOf("p", alice, "wss://not-a-key"),
                    arrayOf("p", bob, bob),
                    arrayOf("p", carol, "0B".repeat(32)),
                ),
                "",
                "22".repeat(64),
            ) as ArchivedIdentitiesListEvent
        assertEquals(listOf(old, other, alice, bob, carol), ev.archivedIdentities())
        assertEquals(mapOf(old to new), ev.replacements())
        assertTrue(ev.pubKeyHints().isEmpty())
    }
}
