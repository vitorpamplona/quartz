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
package com.vitorpamplona.quartz.nip51Lists

import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.nsecToKeyPair
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An edit of a list is stamped past the version it edits by default: NIP-01 keeps the newer
 * `created_at` and breaks a tie on the smaller id, so an edit stamped at or before it is dropped.
 */
class ListEditsSupersedeTest {
    private val signer = NostrSignerInternal("nsec10g0wheggqn9dawlc0yuv6adnat6n09anr7eyykevw2dm8xa5fffs0wsdsr".nsecToKeyPair())
    private val pubA = "c".repeat(63) + "1"
    private val pubB = "c".repeat(63) + "2"
    private val noteA = "a".repeat(64)

    @Test
    fun anEditOfAListFromAClockAheadIsStampedPastIt() =
        runTest {
            val ahead = TimeUtils.now() + 3_600

            val mutes = MuteListEvent.create(UserTag(pubA), isPrivate = true, signer = signer, createdAt = ahead)
            assertEquals(ahead + 1, MuteListEvent.add(mutes, UserTag(pubB), isPrivate = true, signer = signer).createdAt)
            assertEquals(ahead + 1, MuteListEvent.remove(mutes, UserTag(pubA), signer = signer).createdAt)

            val bookmarks = BookmarkListEvent.create(EventBookmark(noteA), isPrivate = false, signer = signer, createdAt = ahead)
            assertEquals(ahead + 1, BookmarkListEvent.remove(bookmarks, EventBookmark(noteA), isPrivate = false, signer = signer).createdAt)

            val follows = ContactListEvent.createFromScratch(emptyList(), null, signer, createdAt = ahead)
            assertEquals(ahead + 1, ContactListEvent.followUser(follows, pubA, signer).createdAt)
        }

    @Test
    fun anEditOfAnOldListIsStampedNow() =
        runTest {
            val before = TimeUtils.now()
            val mutes = MuteListEvent.create(UserTag(pubA), isPrivate = false, signer = signer, createdAt = 1_700_000_000)

            val edit = MuteListEvent.add(mutes, UserTag(pubB), isPrivate = false, signer = signer)

            assertTrue(edit.createdAt >= before, "an edit of an old version is stamped with the clock")
        }
}
