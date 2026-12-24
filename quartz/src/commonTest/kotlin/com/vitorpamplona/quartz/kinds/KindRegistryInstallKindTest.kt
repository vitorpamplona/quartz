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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.utils.EventBuilder
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [KindRegistry.install] for one kind, and the deprecated `EventFactory.factories` map that it
 * replaces, which still works through the registry. The registry is one per process and has no
 * uninstall, so each test takes a ten-digit kind of its own: no Quartz kind is there, the sweeps
 * over 0..65535 (`KindRegistryGoldenTest`, `SearchableKindsTest`, …) never see them, and no
 * other test's event gets there by an edit of a few characters (`KiteReaderPinnedTest` pins what
 * 50,000 random edits of real events parse into, and five-digit kinds here broke it).
 */
class KindRegistryInstallKindTest {
    private val id = "a".repeat(64)

    private class AppEvent(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ) : Event(id, pubKey, createdAt, kind, tags, content, sig)

    private class OtherAppEvent(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ) : Event(id, pubKey, createdAt, kind, tags, content, sig)

    private fun builderOf(kind: Int) = EventBuilder { id, pubKey, createdAt, tags, content, sig -> AppEvent(id, pubKey, createdAt, kind, tags, content, sig) }

    private fun otherBuilderOf(kind: Int) = EventBuilder { id, pubKey, createdAt, tags, content, sig -> OtherAppEvent(id, pubKey, createdAt, kind, tags, content, sig) }

    private fun parse(kind: Int) = EventFactory.create<Event>(id, id, 1L, kind, emptyArray(), "", id)

    @Test
    fun anInstalledKindParsesTyped() {
        val kind = 2_000_070_901
        assertFalse(EventFactory.isKnownKind(kind))
        assertEquals(Event::class, parse(kind)::class)

        KindRegistry.install(kind, builderOf(kind))

        val event = parse(kind)
        assertTrue(event is AppEvent)
        assertEquals(kind, event.kind)
        assertTrue(EventFactory.isKnownKind(kind))
        assertTrue(KindRegistry.builds(kind))
        assertTrue(kind in KindRegistry.kinds)
        assertTrue(EventFactory.probe(kind) is AppEvent)
    }

    @Test
    fun aKindPastTheNip01RangeInstallsToo() {
        val kind = 2_000_070_001
        KindRegistry.install(kind, builderOf(kind))
        assertTrue(parse(kind) is AppEvent)
    }

    @Test
    fun theFirstBuilderForAKindKeepsIt() {
        val kind = 2_000_070_902
        KindRegistry.install(kind, builderOf(kind))
        KindRegistry.install(kind, otherBuilderOf(kind))
        assertTrue(parse(kind) is AppEvent)
    }

    @Test
    fun aKindAModuleOwnsKeepsTheModulesClass() {
        KindRegistry.install(DeletionRequestEvent.KIND, builderOf(DeletionRequestEvent.KIND))
        assertTrue(parse(DeletionRequestEvent.KIND) is DeletionRequestEvent)
    }

    @Test
    fun anInstalledKindIsNoModule() {
        val kind = 2_000_070_903
        KindRegistry.install(kind, builderOf(kind))
        assertTrue(KindRegistry.modules.none { kind in it.kinds })
    }

    @Test
    fun aBuilderThatNeedsTagsProbesAsAPlainEvent() {
        val kind = 2_000_070_904
        KindRegistry.install(kind) { _, _, _, _, _, _ -> throw IllegalArgumentException("no tags") }
        assertEquals(Event::class, EventFactory.probe(kind)::class)
        // The sweeps over every kind still run.
        KindRegistry.searchableKinds
        KindRegistry.contentFormats
    }

    @Suppress("DEPRECATION") // the map is the subject
    @Test
    fun theDeprecatedFactoriesMapStillBuildsThroughTheRegistry() {
        val kind = 2_000_070_905
        EventFactory.factories[kind] = builderOf(kind)
        try {
            assertTrue(parse(kind) is AppEvent)
            assertTrue(EventFactory.isKnownKind(kind))
            assertTrue(KindRegistry.builds(kind))
        } finally {
            EventFactory.factories.remove(kind)
        }
        assertEquals(Event::class, parse(kind)::class)
        assertFalse(EventFactory.isKnownKind(kind))
        assertFalse(KindRegistry.builds(kind))
    }

    @Suppress("DEPRECATION") // the map is the subject
    @Test
    fun anInstalledKindWinsOverTheFactoriesMap() {
        val kind = 2_000_070_906
        EventFactory.factories[kind] = otherBuilderOf(kind)
        try {
            KindRegistry.install(kind, builderOf(kind))
            assertTrue(parse(kind) is AppEvent)
        } finally {
            EventFactory.factories.remove(kind)
        }
        assertTrue(parse(kind) is AppEvent)
    }

    @Suppress("DEPRECATION") // the map is the subject
    @Test
    fun theFactoriesMapNeverReplacesAModulesKind() {
        EventFactory.factories[DeletionRequestEvent.KIND] = builderOf(DeletionRequestEvent.KIND)
        try {
            assertTrue(parse(DeletionRequestEvent.KIND) is DeletionRequestEvent)
        } finally {
            EventFactory.factories.remove(DeletionRequestEvent.KIND)
        }
    }
}
