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
package com.vitorpamplona.quartz.buzz.membershipAuthority

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** NIP-MA reader rules (docs/nips/NIP-MA.md "Reader algorithm" and its examples, buzz #10450). */
class MembershipAuthorityTest {
    private val authority = "a1".repeat(32)
    private val other = "b2".repeat(32)
    private val creator = "c3".repeat(32)
    private val member = "d4".repeat(32)
    private val channel = "3f2a7b1c-0d4e-4f5a-8b6c-9d0e1f2a3b4c"
    private val community = "6b1c9e2f-1a2b-4c3d-8e9f-0a1b2c3d4e5f"
    private val now = 1_770_000_000L

    private fun list(
        signer: String = authority,
        createdAt: Long = now - 60,
        id: String = "0b".repeat(32),
        tags: List<Array<String>> = standard(),
    ): Event = EventFactory.create(id, signer, createdAt, GroupMembersEvent.KIND, tags.toTypedArray(), "", "00".repeat(64))

    private fun standard(
        type: String = "group",
        comm: String = community,
        validUntil: String? = (now + 3600).toString(),
        members: List<Array<String>> = listOf(arrayOf("p", creator, "", "owner"), arrayOf("p", member, "", "member")),
        extra: List<Array<String>> = emptyList(),
    ): List<Array<String>> =
        listOfNotNull(
            arrayOf("d", channel),
            arrayOf("t", type),
            arrayOf("P", creator),
            arrayOf("community", comm),
            validUntil?.let { arrayOf("valid_until", it) },
        ) + members + extra

    private fun parse(event: Event) = MembershipAuthority.parseList(event, authority, channel, community)

    private fun malformed(
        event: Event,
        reason: MalformedList,
    ) = assertEquals(ParsedList.Malformed(reason), parse(event))

    @Test
    fun example1AFreshListGrants() {
        val parsed = assertIs<ParsedList.Ok>(parse(list()))
        assertEquals(mapOf(creator to "owner", member to "member"), parsed.list.grants(now))
        assertEquals("group", parsed.list.channelType)
        assertNull(parsed.list.nextAuthority)
    }

    @Test
    fun examples2To4FollowNip01Ordering() {
        val held = assertIs<ParsedList.Ok>(parse(list(createdAt = now - 60, id = "0b".repeat(32)))).list
        val older = assertIs<ParsedList.Ok>(parse(list(createdAt = now - 120))).list
        val sameTimeLowerId = assertIs<ParsedList.Ok>(parse(list(createdAt = now - 60, id = "0a".repeat(32)))).list
        val sameTimeHigherId = assertIs<ParsedList.Ok>(parse(list(createdAt = now - 60, id = "0c".repeat(32)))).list
        assertFalse(older.isNewerThan(held))
        assertTrue(sameTimeLowerId.isNewerThan(held))
        assertFalse(sameTimeHigherId.isNewerThan(held))
    }

    @Test
    fun examples5To9dAreMalformed() {
        malformed(list(signer = other), MalformedList.WRONG_SIGNER)
        malformed(list(tags = standard(comm = "00000000-0000-0000-0000-000000000000")), MalformedList.COMMUNITY)
        malformed(list(tags = standard(members = listOf(arrayOf("p", creator, "", "owner"), arrayOf("p", creator, "", "member")))), MalformedList.DUPLICATE_MEMBER)
        malformed(list(tags = standard(members = listOf(arrayOf("p", member, "", "member")))), MalformedList.NO_OWNER)
        malformed(list(tags = standard(members = listOf(arrayOf("p", creator, "", "owner"), arrayOf("p", member, "", "superuser")))), MalformedList.MEMBER_TAG)
        malformed(list(tags = standard(extra = listOf(arrayOf("t")))), MalformedList.CHANNEL_TYPE)
        malformed(list(tags = standard(extra = listOf(arrayOf("P", other)))), MalformedList.CREATOR)
        assertEquals(
            ParsedList.Malformed(MalformedList.CHANNEL_TYPE),
            MembershipAuthority.parseList(list(tags = standard(type = "stream")), authority, channel, community, channelType = "group"),
        )
        malformed(list(tags = standard(members = listOf(arrayOf("p", creator, "owner")))), MalformedList.MEMBER_TAG)
        malformed(list(tags = listOf(arrayOf("d", channel, "extra")) + standard().drop(1)), MalformedList.CHANNEL)
        // A relay hint in the third slot, or an uppercase key, is no member tag either.
        malformed(list(tags = standard(members = listOf(arrayOf("p", creator, "wss://r", "owner")))), MalformedList.MEMBER_TAG)
        malformed(list(tags = standard(members = listOf(arrayOf("p", creator.uppercase(), "", "owner")))), MalformedList.MEMBER_TAG)
        malformed(list(tags = standard(validUntil = "0123")), MalformedList.VALID_UNTIL)
        malformed(list(tags = standard(extra = listOf(arrayOf("membership_authority", "nobody")))), MalformedList.NEXT_AUTHORITY)
    }

    @Test
    fun examples10To13FreshnessAndValidUntil() {
        assertTrue(MembershipAuthority.isFromFuture(now + 3600, now))
        assertFalse(MembershipAuthority.isFromFuture(now + 600, now))
        val noValidUntil = assertIs<ParsedList.Ok>(parse(list(tags = standard(validUntil = null)))).list
        assertNull(noValidUntil.grants(now))
        val expired = assertIs<ParsedList.Ok>(parse(list(tags = standard(validUntil = (now - 1).toString())))).list
        assertNull(expired.grants(now))
        // valid_until is inclusive.
        val lastSecond = assertIs<ParsedList.Ok>(parse(list(tags = standard(validUntil = now.toString())))).list
        assertEquals(2, lastSecond.grants(now)?.size)
    }

    @Test
    fun examples15And18HandOffs() {
        val toB = assertIs<ParsedList.Ok>(parse(list(tags = standard(extra = listOf(arrayOf("membership_authority", other)))))).list
        assertEquals(NextAuthority.Key(other), toB.nextAuthority)
        val toRelay = assertIs<ParsedList.Ok>(parse(list(tags = standard(extra = listOf(arrayOf("membership_authority", "none")))))).list
        assertEquals(NextAuthority.Relay, toRelay.nextAuthority)
    }

    @Test
    fun theRelaySignedMetadataNamesTheAuthorityAndCommunity() {
        val meta =
            EventFactory.create(
                "00".repeat(32),
                "ee".repeat(32),
                now,
                GroupMetadataEvent.KIND,
                arrayOf(arrayOf("d", channel), arrayOf("name", "x"), arrayOf("membership_authority", authority), arrayOf("community", community)),
                "",
                "00".repeat(64),
            ) as GroupMetadataEvent
        assertEquals(authority, meta.membershipAuthority())
        assertEquals(community, meta.buzzCommunity())
        // Only a 64-character lowercase hex key names one.
        assertNull(MembershipAuthority.authorityOf(arrayOf(arrayOf("membership_authority", authority.uppercase()))))
        assertTrue(MembershipAuthority.isPendingReply("pending: stored as a request"))
        assertFalse(MembershipAuthority.isPendingReply("duplicate: already a member"))
        assertFalse(MembershipAuthority.isPendingReply(null))
    }
}
