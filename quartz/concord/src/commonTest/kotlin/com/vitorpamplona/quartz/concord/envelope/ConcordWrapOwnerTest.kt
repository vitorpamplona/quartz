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
package com.vitorpamplona.quartz.concord.envelope

import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.concord.crypto.ConcordLabels
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** CORD-01 "Deletions": an author's own wrap carries their derived wrap-owner key as its `p`. */
class ConcordWrapOwnerTest {
    private val keys = KeyPair()
    private val author = NostrSignerInternal(keys)
    private val stream = ConcordKeyDerivation.groupKey(ConcordLabels.CHANNEL, ByteArray(32) { 7 }, ByteArray(32) { 0x33 }, 0)

    private fun rumor(): Event =
        RumorAssembler.assembleRumor<Event>(
            pubKey = author.pubKey,
            createdAt = 1_700_000_000L,
            kind = 9,
            tags = arrayOf(arrayOf("channel", "abc"), arrayOf("epoch", "0")),
            content = "hi",
        )

    @Test
    fun anOwnedWrapCarriesTheDerivedOwnerAndStillOpens() =
        runTest {
            val r = rumor()
            val wrap = ConcordStreamEnvelope.wrapOwned(r, stream, author, keys.privKey, encrypted = true)
            val owner = ConcordWrapOwner.key(keys.privKey!!, stream.publicKey, r.id)
            assertTrue(ConcordWrapOwner.owns(wrap, owner))
            assertEquals(r.id, ConcordStreamEnvelope.openOrNull(wrap, stream)?.rumor?.id)
            // Another rumor's owner key is another key: one deletion never names two messages.
            val other = ConcordWrapOwner.key(keys.privKey!!, stream.publicKey, "11".repeat(32))
            assertFalse(ConcordWrapOwner.owns(wrap, other))
            // Without the secret the p is a fresh key nobody can re-derive.
            val anon = ConcordStreamEnvelope.wrapOwned(r, stream, author, null, encrypted = true)
            assertFalse(ConcordWrapOwner.owns(anon, owner))
        }

    @Test
    fun aGiftwrapDeletionIsSignedByTheOwnerNamesTheKindAndExpires() {
        val owner = ConcordWrapOwner.key(keys.privKey!!, stream.publicKey, "22".repeat(32))
        val del = ConcordWrapOwner.deletion(listOf("aa".repeat(32)), owner, 1_000L)
        assertEquals(5, del.kind)
        assertEquals(owner.publicKeyHex, del.pubKey)
        assertEquals(listOf("e", "aa".repeat(32)), del.tags[0].toList())
        assertEquals(listOf("k", "1059"), del.tags[1].toList())
        assertEquals((1_000L + ConcordWrapOwner.WRAP_DELETION_EXPIRY_SECS).toString(), del.tags[2][1])
        assertTrue(del.verify())
        assertNotEquals(author.pubKey, del.pubKey)
    }

    @Test
    fun anInStreamDeleteExpiresOnlyOnceBothScrubsLanded() {
        assertNull(ConcordWrapOwner.scrubbedDeleteExpiry(byOwner = true, byPlane = false, messageExpiry = null, now = 10))
        assertEquals(10 + ConcordWrapOwner.SCRUBBED_DELETE_EXPIRY_SECS, ConcordWrapOwner.scrubbedDeleteExpiry(true, true, null, 10))
        assertEquals(50L, ConcordWrapOwner.scrubbedDeleteExpiry(true, true, 50L, 10))
    }
}
