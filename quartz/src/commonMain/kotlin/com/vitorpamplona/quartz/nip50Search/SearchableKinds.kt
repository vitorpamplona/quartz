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
package com.vitorpamplona.quartz.nip50Search

import com.vitorpamplona.quartz.kinds.KindRegistry

/**
 * Every kind [com.vitorpamplona.quartz.utils.EventFactory] builds a [SearchableEvent] for.
 *
 * The list exists because the question "does this kind carry text worth matching?" was being
 * answered by hand in four places at once — a relay allowlist, a local denylist, a search-token
 * alias table, and this interface — and the four disagreed. [SearchableEvent] is the only one of
 * them that is a fact about the protocol rather than a guess about it, so it is the one the
 * others should be derived from, and this is that fact in a form the rest of the codebase can
 * read.
 *
 * ## A view of the registry
 *
 * It was a list written out by hand while [com.vitorpamplona.quartz.utils.EventFactory] was a
 * `when`; now it is what [KindRegistry] answers: the installed kinds whose probe is a
 * [SearchableEvent], built once, the first time it is read (one event per installed kind).
 * `SearchableKindsTest` still builds every kind from 0 to 65535 and asserts this list is exactly
 * the set that came back searchable, and `KindRegistryGoldenTest` pins it.
 *
 * ## "EventFactory builds", not "the class implements"
 *
 * These are not the same set, and the difference is a real defect rather than a subtlety: a class
 * can implement [SearchableEvent] and never be registered in the factory, in which case its events
 * parse as a plain [com.vitorpamplona.quartz.nip01Core.core.Event] and nothing ever calls its
 * `indexableContent()`. `FeedDefinitionEvent` (31890) was in exactly that state until it was
 * registered. Since an unregistered kind cannot be searched no matter what it declares, the
 * reachable set is the one worth listing — but an unreachable one is a bug in the factory, not a
 * decision (the few classes still left out of it, like Buzz's 9041 unban and 49001 media record,
 * are left out on purpose and say so in their KDoc).
 */
object SearchableKinds {
    /** Sorted ascending. */
    val ALL: List<Int> get() = KindRegistry.searchableKinds
}
