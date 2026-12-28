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
package com.vitorpamplona.quartz.nip59Giftwrap.seals

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SealClientTagTest {
    private val sender = NostrSignerInternal(KeyPair())
    private val receiver = NostrSignerInternal(KeyPair())

    /**
     * NIP-59 wants a seal's tags empty. The signer that stamps the client on every event stamped the
     * seal too, and the receiver then read that tag as one of the message's.
     */
    @Test
    fun aSealCarriesNoClientTagAndTheUnsealedIdMatchesItsTags() =
        runTest {
            val tagging = NostrSignerWithClientTag(sender, "Test")
            val note = tagging.sign(TextNoteEvent.build("hello"))

            val seal = SealEvent.create(note, receiver.pubKey, tagging)
            assertEquals(emptyList(), seal.tags.map { it.toList() })

            val opened = seal.unsealThrowing(receiver)
            assertEquals(note.id, opened.id)
            assertEquals(note.tags.map { it.toList() }, opened.tags.map { it.toList() })
        }
}
