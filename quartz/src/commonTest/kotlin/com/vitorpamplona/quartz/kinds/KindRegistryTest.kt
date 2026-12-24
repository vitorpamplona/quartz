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
import com.vitorpamplona.quartz.nip10Notes.Nip10NotesKindModule
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KindRegistryTest {
    /** With no opt-out, the registry installs every module before the app asks for anything. */
    @Test
    fun everyModuleIsInstalledByDefault() {
        val installed = KindRegistry.modules.toSet()
        val missing = AllKinds.modules.filter { it !in installed }
        assertTrue(missing.isEmpty(), "not installed: $missing")
    }

    @Test
    fun theMachineryIsPartOfAllKinds() {
        val all = AllKinds.modules.toSet()
        assertTrue(MachineryKinds.modules.all { it in all })
    }

    @Test
    fun allKindsListsEachModuleOnce() {
        assertEquals(AllKinds.modules.size, AllKinds.modules.toSet().size)
    }

    /** Installing an installed module again changes nothing. */
    @Test
    fun installingAModuleTwiceKeepsOneCopy() {
        val before = KindRegistry.modules.size
        KindRegistry.install(Nip10NotesKindModule)
        KindRegistry.install(listOf(Nip10NotesKindModule, Nip10NotesKindModule))
        assertEquals(before, KindRegistry.modules.size)
        assertIs<TextNoteEvent>(EventFactory.create<Event>("0", "0", 0L, TextNoteEvent.KIND, emptyArray(), "", ""))
    }

    /** One owner per kind: a second owner would be silently ignored, so Quartz's own modules must never collide. */
    @Test
    fun noKindHasTwoOwners() {
        val owned = AllKinds.modules.flatMap { it.kinds.toList() }
        val twice = owned.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue(twice.isEmpty(), "kinds owned by more than one module: $twice")
    }

    /** A claim with no owner would build nothing for the tags it rejects; every claimed kind has an owner. */
    @Test
    fun everyClaimedKindHasAnOwner() {
        val owned = AllKinds.modules.flatMap { it.kinds.toList() }.toSet()
        val orphan = AllKinds.modules.flatMap { it.claims.toList() }.filter { it !in owned }
        assertTrue(orphan.isEmpty(), "claimed kinds no module owns: $orphan")
    }

    /** Every module names the kinds it owns, and only kinds it owns or claims. */
    @Test
    fun eachModuleNamesItsOwnKinds() {
        AllKinds.modules.forEach { module ->
            val own = module.kinds.toSet() + module.claims.toSet()
            val stray = module.names.keys.filter { it !in own }
            assertTrue(stray.isEmpty(), "$module names kinds it does not own: $stray")
        }
    }
}
