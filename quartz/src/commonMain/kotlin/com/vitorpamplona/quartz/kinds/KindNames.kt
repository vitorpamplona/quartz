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

/**
 * Human-readable label and defining NIP for a Nostr event kind.
 */
data class KindName(
    val name: String,
    val nip: String?,
)

/**
 * Canonical, **i18n-free** registry mapping event-kind numbers to an English
 * label and the NIP that defines them. This is the single source of truth for
 * "what is kind N" across the project:
 *
 *  - headless consumers (the `amy` CLI) print [nameFor] directly;
 *  - localized front ends (the Android app) overlay their own translated
 *    strings on top and fall back to [nameFor] for kinds they don't translate.
 *
 * Each kind's label lives in its package's [KindModule], beside the class it names;
 * translations are a platform concern layered on top, never a fork of this data.
 */
object KindNames {
    /**
     * Every installed kind's label, by kind, ascending: each [KindModule]'s [KindModule.names],
     * gathered by [KindRegistry]. A kind whose module isn't installed has no name here.
     */
    val names: Map<Int, KindName> get() = KindRegistry.names

    fun infoFor(kind: Int): KindName? = names[kind]

    fun nameFor(kind: Int): String? = names[kind]?.name

    fun nipFor(kind: Int): String? = names[kind]?.nip

    /** Case-insensitive substring search by label; returns matching (kind, info) sorted by kind. */
    fun search(query: String): List<Pair<Int, KindName>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return names.entries
            .filter {
                it.value.name
                    .lowercase()
                    .contains(q)
            }.map { it.key to it.value }
            .sortedBy { it.first }
    }
}
