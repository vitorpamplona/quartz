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
package com.vitorpamplona.quartz.nip01Core.relay.filters

import com.vitorpamplona.quartz.nip01Core.core.Event

/**
 * Whether one event satisfies one filter's NIP-01 fields.
 *
 * This runs once per event per candidate filter, which on a full-cache scan means tens of
 * thousands of times per keystroke — so it allocates nothing. That is the whole design
 * constraint here and the reason for the hand-rolled loops: `tags.forEach { it.toSet() }` built
 * a `Set` per event per tag key, `tagsAll` built one more plus a full tag walk, and the stdlib
 * `any` allocated an iterator over the tag array each time. All three are gone; the loops below
 * read the same data in place.
 *
 * Most lists a filter carries are short — a handful of values per key — so a linear `contains`
 * over them beats hashing, and needs no allocation to do it. Long ones (a follow feed's 500
 * authors, a thread's hundreds of `#e` ids) are not: [Filter.match] goes through a
 * [FilterMatchPlan] it builds once per filter, which holds a hash set for every list longer
 * than [FilterMatchPlan.SET_THRESHOLD] and the tag maps as arrays (no entry iterator per call).
 */
object FilterMatcher {
    fun match(
        event: Event,
        ids: List<String>? = null,
        authors: List<String>? = null,
        kinds: List<Int>? = null,
        tags: Map<String, List<String>>? = null,
        tagsAll: Map<String, List<String>>? = null,
        since: Long? = null,
        until: Long? = null,
    ): Boolean {
        if (ids != null && !ids.contains(event.id)) return false
        if (kinds != null && !containsKind(kinds, event.kind)) return false
        if (authors != null && !authors.contains(event.pubKey)) return false

        // AND between keys, OR between values: the event must carry at least one of each key's values.
        if (tags != null) {
            for ((name, values) in tags) {
                if (!hasAnyTagValue(event, name, values)) return false
            }
        }

        // AND between keys, AND between values: the event must carry every one of each key's values.
        if (tagsAll != null) {
            for ((name, values) in tagsAll) {
                for (i in values.indices) {
                    if (!hasTagValue(event, name, values[i])) return false
                }
            }
        }

        if (since != null && event.createdAt < since) return false
        if (until != null && event.createdAt > until) return false

        return true
    }

    /** As [match], with [plan]'s precomputed sets and tag arrays in place of the filter's lists and maps. */
    internal fun match(
        event: Event,
        plan: FilterMatchPlan,
        kinds: List<Int>?,
        since: Long?,
        until: Long?,
    ): Boolean {
        if (plan.ids != null && !plan.ids.contains(event.id)) return false
        if (kinds != null && !containsKind(kinds, event.kind)) return false
        if (plan.authors != null && !plan.authors.contains(event.pubKey)) return false

        val tags = plan.tags
        if (tags != null) {
            for (i in tags.indices) {
                val key = tags[i]
                if (!hasAnyTagValue(event, key.name, key.lookup)) return false
            }
        }

        val tagsAll = plan.tagsAll
        if (tagsAll != null) {
            for (i in tagsAll.indices) {
                val key = tagsAll[i]
                val values = key.list
                for (j in values.indices) {
                    if (!hasTagValue(event, key.name, values[j])) return false
                }
            }
        }

        if (since != null && event.createdAt < since) return false
        if (until != null && event.createdAt > until) return false

        return true
    }

    /** Does the event carry `name` with any of `values`? Walks the tag array in place. */
    private fun hasAnyTagValue(
        event: Event,
        name: String,
        values: Collection<String>,
    ): Boolean {
        val tags = event.tags
        for (i in tags.indices) {
            val tag = tags[i]
            if (tag.size > 1 && tag[0] == name && values.contains(tag[1])) return true
        }
        return false
    }

    /** Does the event carry `name` with exactly `value`? */
    private fun hasTagValue(
        event: Event,
        name: String,
        value: String,
    ): Boolean {
        val tags = event.tags
        for (i in tags.indices) {
            val tag = tags[i]
            if (tag.size > 1 && tag[0] == name && tag[1] == value) return true
        }
        return false
    }

    /** `kinds.contains(kind)` without boxing [kind]: this runs once per live subscription per accepted event. */
    private fun containsKind(
        kinds: List<Int>,
        kind: Int,
    ): Boolean {
        for (i in kinds.indices) if (kinds[i] == kind) return true
        return false
    }
}

/**
 * What [FilterMatcher] reads from one [Filter], prepared once: each list longer than
 * [SET_THRESHOLD] becomes a hash set, shorter ones stay lists (a linear scan of a few entries
 * beats hashing), and the tag maps become arrays. Built from the filter's own immutable fields,
 * so two threads that race to build it build the same thing.
 */
internal class FilterMatchPlan(
    ids: List<String>?,
    authors: List<String>?,
    tags: Map<String, List<String>>?,
    tagsAll: Map<String, List<String>>?,
) {
    /** One tag key: its values as given, and [lookup], the set or list `contains` runs on. */
    class TagKey(
        val name: String,
        val list: List<String>,
        val lookup: Collection<String>,
    )

    val ids: Collection<String>? = ids?.let(::lookup)
    val authors: Collection<String>? = authors?.let(::lookup)
    val tags: Array<TagKey>? = tags?.let { map -> toKeys(map, ::lookup) }

    // Every value is checked in turn, so no set.
    val tagsAll: Array<TagKey>? = tagsAll?.let { map -> toKeys(map) { it } }

    companion object {
        const val SET_THRESHOLD = 16

        private fun lookup(values: List<String>): Collection<String> = if (values.size > SET_THRESHOLD) values.toHashSet() else values

        private inline fun toKeys(
            map: Map<String, List<String>>,
            values: (List<String>) -> Collection<String>,
        ): Array<TagKey> {
            val keys = arrayOfNulls<TagKey>(map.size)
            var i = 0
            for ((name, list) in map) keys[i++] = TagKey(name, list, values(list))
            @Suppress("UNCHECKED_CAST")
            return keys as Array<TagKey>
        }
    }
}
