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
package com.vitorpamplona.quartz.nip59Giftwrap.rumors

import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RumorAuthoredByTest {
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    @Test
    fun anUnsignedTemplateSealsAsTheSignersOwn() =
        runTest {
            val rumor = Rumor.fromJson("""{"kind":14,"content":"hi","tags":[["p","${bob.pubKey}"]]}""").authoredBy(alice.pubKey, defaultCreatedAt = 1_700_000_000)

            assertEquals(alice.pubKey, rumor.pubKey)
            assertEquals(1_700_000_000, rumor.createdAt)
            assertEquals(EventHasher.hashId(alice.pubKey, 1_700_000_000, 14, rumor.tags!!, "hi"), rumor.id)

            val seal = SealEvent.create(rumor, bob.pubKey, alice)
            // What a strict receiver compares: the claimed author and id against the seal's.
            val received = seal.unsealRumorThrowing(bob)
            assertEquals(seal.pubKey, received.pubKey)
            assertEquals(rumor.id, seal.unsealed(received).id)
        }

    @Test
    fun anotherAuthorsEventKeepsItsDateAndGetsANewId() {
        val theirs = Rumor("f".repeat(64), bob.pubKey, 1_600_000_000, 1, emptyArray(), "theirs")
        val mine = theirs.authoredBy(alice.pubKey)
        assertEquals(1_600_000_000, mine.createdAt)
        assertEquals(alice.pubKey, mine.pubKey)
        assertEquals(EventHasher.hashId(alice.pubKey, 1_600_000_000, 1, emptyArray(), "theirs"), mine.id)
    }

    @Test
    fun aRumorNeedsAKind() {
        assertFailsWith<IllegalArgumentException> { Rumor.fromJson("""{"content":"hi"}""").authoredBy(alice.pubKey) }
    }
}
