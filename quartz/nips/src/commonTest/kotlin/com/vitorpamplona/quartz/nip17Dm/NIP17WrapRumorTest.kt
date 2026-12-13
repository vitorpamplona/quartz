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
package com.vitorpamplona.quartz.nip17Dm

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A client shows its own message under the rumor's id before anything is signed, then wraps that
 * same rumor: every recipient opens the message under the id already shown.
 */
class NIP17WrapRumorTest {
    private val inner = NostrSignerInternal(KeyPair())
    private val sender = NostrSignerWithClientTag(inner, "Test App")
    private val recipients = List(3) { NostrSignerInternal(KeyPair()) }
    private val everyone = recipients + inner
    private val template = ChatMessageEvent.build("hi", recipients.map { PTag(it.pubKey) })

    @Test
    fun everyRecipientOpensTheRumorShownBeforeSigning() =
        runTest {
            val rumor = RumorAssembler.assembleRumor(sender, template)
            assertTrue(rumor.tags.any { it.firstOrNull() == "client" }, "the client tag the signer stamps is in the rumor")

            val result = NIP17Factory().wrapMessageNIP17(rumor, sender)

            assertEquals(rumor.id, result.msg.id)
            assertEquals(everyone.size, result.wraps.size)
            for (wrap in result.wraps) {
                val recipient = everyone.first { it.pubKey == wrap.recipientPubKey() }
                val seal = wrap.unwrapThrowing(recipient) as SealEvent
                assertEquals(rumor.id, seal.unsealThrowing(recipient).id)
            }
        }

    @Test
    fun theSignedMessageHasTheRumorsId() =
        runTest {
            assertEquals(RumorAssembler.assembleRumor(sender, template).id, sender.sign(template).id)
        }

    @Test
    fun aRumorByAnotherKeyIsRefused() =
        runTest {
            val someoneElse = RumorAssembler.assembleRumor(recipients.first(), template)
            assertFailsWith<IllegalArgumentException> { NIP17Factory().wrapMessageNIP17(someoneElse, sender) }
        }
}
