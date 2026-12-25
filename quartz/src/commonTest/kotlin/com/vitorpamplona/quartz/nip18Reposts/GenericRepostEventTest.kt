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
package com.vitorpamplona.quartz.nip18Reposts

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip70ProtectedEvts.tags.ProtectedTag
import kotlin.test.Test
import kotlin.test.assertEquals

class GenericRepostEventTest {
    private val author = NostrSignerSync()

    private fun note(protected: Boolean): Event = author.sign(1L, 1, if (protected) arrayOf(ProtectedTag.assemble()) else emptyArray(), "hello")

    @Test
    fun embedsAnUnprotectedEvent() {
        val reposted = note(protected = false)
        val repost = GenericRepostEvent.build(EventHintBundle(reposted))
        assertEquals(reposted.toJson(), repost.content)
    }

    @Test
    fun leavesAProtectedEventOutButStillPointsAtIt() {
        // NIP-70: reposts of protected events MUST NOT embed the reposted event.
        val reposted = note(protected = true)
        val repost = GenericRepostEvent.build(EventHintBundle(reposted))
        assertEquals("", repost.content)
        assertEquals(listOf(reposted.id), repost.tags.filter { it[0] == "e" }.map { it[1] })
        assertEquals(listOf(reposted.pubKey), repost.tags.filter { it[0] == "p" }.map { it[1] })
    }
}
