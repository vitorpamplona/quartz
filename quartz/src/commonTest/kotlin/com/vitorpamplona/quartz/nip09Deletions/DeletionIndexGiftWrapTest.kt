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
package com.vitorpamplona.quartz.nip09Deletions

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.kinds.kinds
import com.vitorpamplona.quartz.nip59Giftwrap.HostStub
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A gift wrap is signed by a throwaway key, so the kind 5 that deletes it is signed by its
 * recipient (`Event.owner()`), the one rule the stores already apply.
 */
class DeletionIndexGiftWrapTest {
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())
    private val mallory = NostrSignerInternal(KeyPair())

    @Test
    fun theRecipientDeletesAWrapAddressedToThem() =
        runTest {
            val wrap = GiftWrapEvent.create(alice.sign(ChatEvent.build("spam", createdAt = 1)), bob.pubKey)
            val index = DeletionIndex()
            assertFalse(index.hasBeenDeleted(wrap))

            index.add(bob.sign(DeletionRequestEvent.build(listOf(wrap), createdAt = 2)), wasVerified = false)

            assertTrue(index.hasBeenDeleted(wrap))
            assertNotNull(index.hasBeenDeletedBy(wrap))
        }

    @Test
    fun nobodyElseDeletesIt() =
        runTest {
            val wrap = GiftWrapEvent.create(alice.sign(ChatEvent.build("hi", createdAt = 1)), bob.pubKey)
            val index = DeletionIndex()

            index.add(mallory.sign(DeletionRequestEvent.build(listOf(wrap), createdAt = 2)), wasVerified = false)
            index.add(alice.sign(DeletionRequestEvent.build(listOf(wrap), createdAt = 2)), wasVerified = false)

            assertFalse(index.hasBeenDeleted(wrap), "neither a stranger nor the sender of the rumor owns the wrap")
            assertNull(index.hasBeenDeletedBy(wrap))
        }

    @Test
    fun theWrapOnlyBuilderNamesTheWrapAndNothingInside() =
        runTest {
            val rumor = alice.sign(ChatEvent.build("spam", createdAt = 1))
            val wrap = GiftWrapEvent.create(rumor, bob.pubKey)
            val deletion = bob.sign(DeletionRequestEvent.buildForReceivedGiftWraps(listOf(wrap.id), createdAt = 2))

            assertEquals(listOf(wrap.id), deletion.deleteEventIds())
            assertEquals(listOf(GiftWrapEvent.KIND), deletion.kinds())
            assertTrue(deletion.tags.none { it[0] == "p" }, "no p tags")
            assertFalse(deletion.toJson().contains(rumor.id))

            val index = DeletionIndex()
            index.add(deletion, wasVerified = false)
            assertTrue(index.hasBeenDeleted(wrap))
        }

    @Test
    fun aHostStubKnowsWhoOwnsTheWrap() {
        val wrap = GiftWrapEvent.create(NostrSignerSync().sign(ChatEvent.build("hi", createdAt = 1)), bob.pubKey)
        val stub = HostStub.of(wrap)
        assertEquals(bob.pubKey, stub.owner)
        assertEquals(wrap.pubKey, stub.pubKey)
    }
}
