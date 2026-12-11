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

import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.experimental.ephemChat.list.EphemeralChatListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.BookmarkIdTag
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The builders that take a [PrivateTagsCache] edit a private list without asking the signer to
 * decrypt: the earlier version's plaintext comes from the cache, and the new version's goes into it.
 */
class PrivateTagsCacheEditTest {
    private val signer = CountingSigner(NostrSignerInternal(KeyPair()))
    private val pubA = "c".repeat(63) + "1"
    private val pubB = "c".repeat(63) + "2"
    private val pubC = "c".repeat(63) + "3"

    @Test
    fun privateMuteEditsDecryptTheListOnce() =
        runTest {
            val cache = PrivateTagArrayEventCache<MuteListEvent>(signer)
            // The list as it arrived from a relay: nothing is held for it yet.
            val fromRelay = MuteListEvent.create(UserTag(pubA), isPrivate = true, signer = signer)

            val one = MuteListEvent.add(fromRelay, UserTag(pubB), isPrivate = true, signer = signer, cache = cache)
            val two = MuteListEvent.add(one, UserTag(pubC), isPrivate = true, signer = signer, cache = cache)
            val three = MuteListEvent.remove(two, UserTag(pubA), signer = signer, cache = cache)
            val shown = assertNotNull(cache.privateTags(three))

            assertEquals(1, signer.decrypted, "only the relay's copy was decrypted")
            assertEquals(listOf(pubB, pubC), shown.mapNotNull { (MuteTag.parse(it) as? UserTag)?.pubKey })
            assertEquals(listOf(pubB, pubC), three.decrypt(signer).mapNotNull { (MuteTag.parse(it) as? UserTag)?.pubKey }, "and what was signed matches")
        }

    @Test
    fun aPublicBookmarkEditKeepsThePrivatePartHeld() =
        runTest {
            val cache = PrivateReplaceableTagArrayEventCache<BookmarkListEvent>(signer)
            val noteA = "a".repeat(64)
            val noteB = "b".repeat(64)
            val fromRelay = BookmarkListEvent.create(EventBookmark(noteA), isPrivate = true, signer = signer)

            val private = BookmarkListEvent.add(fromRelay, EventBookmark(noteB), isPrivate = true, signer = signer, cache = cache)
            val public = BookmarkListEvent.add(private, EventBookmark(noteA), isPrivate = false, signer = signer, cache = cache)
            val shown = assertNotNull(cache.privateTags(public))

            assertEquals(1, signer.decrypted)
            assertEquals(listOf(noteA, noteB), shown.mapNotNull { (BookmarkIdTag.parse(it) as? EventBookmark)?.eventId })
        }

    @Test
    fun ephemeralChatEditsDecryptNothingSignedHere() =
        runTest {
            val cache = PrivateTagArrayEventCache<EphemeralChatListEvent>(signer)
            val room = RoomId("general", NormalizedRelayUrl("wss://relay.example/"))
            val empty = EphemeralChatListEvent.create(signer = signer)

            val joined = EphemeralChatListEvent.add(empty, room, isPrivate = true, signer = signer, cache = cache)
            val left = EphemeralChatListEvent.remove(joined, room, signer = signer, cache = cache)

            assertEquals(1, assertNotNull(cache.cachedPrivateTags(joined)).size, "the room joined is held")
            assertEquals(0, cache.privateTagsForEdit(left).size, "an emptied list has no encrypted part")
            assertEquals(0, signer.decrypted, "an empty list has nothing to decrypt, and the rest was put")
        }

    private class CountingSigner(
        private val inner: NostrSignerInternal,
    ) : NostrSigner(inner.pubKey) {
        var decrypted = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T = inner.sign(createdAt, kind, tags, content)

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: String,
        ) = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: String,
        ): String {
            decrypted++
            return inner.nip04Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: String,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: String,
        ): String {
            decrypted++
            return inner.nip44Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: String) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }
}
