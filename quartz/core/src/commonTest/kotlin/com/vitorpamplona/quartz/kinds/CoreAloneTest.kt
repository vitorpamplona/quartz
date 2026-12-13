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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `quartz-core` on its own, the way an app that depends on nothing else gets it: only its own
 * kinds parse typed, and every other kind still parses, as a plain [Event]. The umbrella's
 * `KindRegistryTest` checks the other side, with every module installed.
 */
class CoreAloneTest {
    private val id = "a".repeat(64)

    @Test
    fun onlyTheCoreModuleIsInstalled() {
        assertEquals(listOf("CoreKindModule"), KindRegistry.modules.map { it::class.simpleName })
    }

    @Test
    fun aCoreKindParsesTyped() {
        val event = EventFactory.create<Event>(id, id, 1L, DeletionRequestEvent.KIND, emptyArray(), "", id)
        assertTrue(event is DeletionRequestEvent)
    }

    @Test
    fun theProfileIsACoreKind() {
        val event = EventFactory.create<Event>(id, id, 1L, MetadataEvent.KIND, emptyArray(), "{}", id)
        assertTrue(event is MetadataEvent)
    }

    @Test
    fun aKindFromAnotherModuleParsesAsAPlainEvent() {
        // Kind 1, a text note, and kind 3, a follow list: app kinds, whose classes are in
        // quartz-nips, which this test can't see.
        for (kind in intArrayOf(1, 3)) {
            val event = EventFactory.create<Event>(id, id, 1L, kind, emptyArray(), "{}", id)
            assertEquals(Event::class, event::class)
            assertFalse(EventFactory.isKnownKind(kind))
        }
    }
}
