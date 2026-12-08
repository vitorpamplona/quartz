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
@file:OptIn(NativeRuntimeApi::class)

package com.vitorpamplona.quartz.nip01Core.cache.interning

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlInterner
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The native interners canonicalise like the JVM ones, and let go of what nobody holds. */
class NativeInternersTest {
    private fun note(
        id: HexKey,
        content: String = "hello",
    ) = TextNoteEvent(id, "b".repeat(64), 100, emptyArray(), content, "c".repeat(128))

    @Test
    fun eventsWithTheSameIdResolveToTheFirstInstance() {
        val interner = EventInterner()
        val id = "a".repeat(64)
        val first = note(id)
        val second = note(id)
        assertNotSame(first, second)

        assertSame(first, interner.intern(first))
        assertSame(first, interner.intern(second))
        assertSame(first, interner.get(id))
        assertEquals(1, interner.size())
    }

    @Test
    fun anEventNobodyHoldsIsCollected() {
        val interner = EventInterner()
        val id = internAndDiscardEvent(interner)
        GC.collect()

        assertNull(interner.get(id))
        assertEquals(0, interner.size())
    }

    @Test
    fun relaysWithTheSameUrlResolveToTheFirstInstance() {
        val interner = RelayUrlInterner()
        val first = NormalizedRelayUrl("wss://native-intern.example.com/")
        val second = NormalizedRelayUrl("wss://native-intern.example.com/")

        assertSame(first, interner.intern(first))
        assertSame(first, interner.intern(second))
        assertSame(first, interner.get("wss://native-intern.example.com/"))
    }

    @Test
    fun aRelayNobodyHoldsIsCollected() {
        val interner = RelayUrlInterner()
        internAndDiscardRelay(interner)
        GC.collect()

        assertNull(interner.get("wss://native-gone.example.com/"))
    }

    private fun internAndDiscardEvent(interner: EventInterner): HexKey {
        val event = note("d".repeat(64), "discarded")
        interner.intern(event)
        return event.id
    }

    private fun internAndDiscardRelay(interner: RelayUrlInterner) {
        interner.intern(NormalizedRelayUrl("wss://native-gone.example.com/"))
    }
}
