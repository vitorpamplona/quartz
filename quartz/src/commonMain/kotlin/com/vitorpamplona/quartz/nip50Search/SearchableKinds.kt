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
 * Every kind whose class Quartz builds as a [SearchableEvent], ascending: the kinds a relay's
 * NIP-50 search allowlist, a local store's full-text index and a search-token alias table should
 * cover.
 *
 * The question "does this kind carry text worth matching?" used to be answered by hand in four
 * places at once, and the four disagreed. [SearchableEvent] is the only one of them that is a fact
 * about the protocol, so this list is derived from it: [KindRegistry] probes each kind it builds
 * and keeps those whose class is searchable. "Builds", not "the class implements": a class no
 * [com.vitorpamplona.quartz.kinds.KindModule] builds is never parsed, so it is never searched.
 */
object SearchableKinds {
    /** Sorted ascending. */
    val ALL: List<Int> get() = KindRegistry.searchableKinds
}
