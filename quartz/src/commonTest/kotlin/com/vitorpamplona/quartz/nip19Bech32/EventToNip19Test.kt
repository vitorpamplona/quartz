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
package com.vitorpamplona.quartz.nip19Bech32

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class EventToNip19Test {
    private val id = "a".repeat(64)
    private val author = "b".repeat(64)
    private val relays = listOf("wss://a.example.com", "wss://b.example.com").map { RelayUrlNormalizer.normalize(it) }

    // A plain Event: what an addressable kind Quartz has no class for parses to.
    private fun entityOf(
        kind: Int,
        vararg tags: Array<String>,
    ) = Nip19Parser.uriToRoute(Event(id, author, 1, kind, arrayOf(*tags), "", "").toNIP19(relays))!!.entity

    @Test
    fun anAddressableKindIsAnNaddrWhateverItsClass() {
        val address = assertIs<NAddress>(entityOf(39_999, arrayOf("d", "x")))
        assertEquals(39_999, address.kind)
        assertEquals(author, address.author)
        assertEquals("x", address.dTag)
        assertEquals(relays, address.relay)
    }

    @Test
    fun everythingElseIsAnNevent() {
        for (entity in listOf(
            entityOf(1, arrayOf("d", "x")),
            entityOf(10_002),
            entityOf(30_023, arrayOf("d", "")),
            entityOf(30_023),
            entityOf(30_023, arrayOf("d", "x".repeat(256))),
        )) {
            val event = assertIs<NEvent>(entity)
            assertEquals(id, event.hex)
            assertEquals(author, event.author)
            assertEquals(relays, event.relay)
        }
    }
}
