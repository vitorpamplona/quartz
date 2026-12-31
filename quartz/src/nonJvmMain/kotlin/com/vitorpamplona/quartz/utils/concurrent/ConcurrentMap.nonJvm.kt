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
package com.vitorpamplona.quartz.utils.concurrent

import com.vitorpamplona.quartz.utils.cache.StripedHashMap

// Over StripedHashMap, the table behind LargeCache and ConcurrentHashCache here: a write costs
// O(1) and takes one stripe's lock, a read takes none. This used to be copy-on-write, O(n) per
// write, which the relay client cannot afford: PoolRequests keeps every open subscription in one
// of these, on iOS as much as on the JVM.
//
// No caller's lambda, and no equals() of a value, runs under a stripe lock: the compound
// operations read, compute, and publish only if what they read is still there, or start over.
actual class ConcurrentMap<K : Any, V : Any> {
    // Fewer locks than a big cache has: every open subscription holds several of these maps, mostly
    // of a few relays each, and creating the locks (a Foundation object each on Apple) is most of
    // what an empty one costs.
    private val map = StripedHashMap<K, V>(stripes = 4)

    actual operator fun get(key: K): V? = map.get(key)

    actual operator fun set(
        key: K,
        value: V,
    ) = map.put(key, value)

    actual fun getOrPut(
        key: K,
        defaultValue: () -> V,
    ): V {
        map.get(key)?.let { return it }
        val value = defaultValue()
        return map.putIfAbsent(key, value) ?: value
    }

    actual fun merge(
        key: K,
        value: V,
        remap: (old: V, new: V) -> V,
    ): V {
        while (true) {
            val old = map.get(key) ?: map.putIfAbsent(key, value) ?: return value
            val merged = remap(old, value)
            if (map.replace(key, old, merged)) return merged
        }
    }

    actual fun remove(key: K): V? = map.remove(key)

    actual fun putIfAbsent(
        key: K,
        value: V,
    ): V? = map.putIfAbsent(key, value)

    actual fun remove(
        key: K,
        value: V,
    ): Boolean {
        while (true) {
            // Equal, as ConcurrentHashMap compares, but the entry removed is the one compared.
            val current = map.get(key) ?: return false
            if (current != value) return false
            if (map.remove(key, current)) return true
        }
    }

    actual fun clear() = map.clear()

    actual fun size(): Int = map.size()

    actual fun snapshot(): Map<K, V> = map.toHashMap()

    // A copy, not a view of the table: Kotlin/Native's toList() and sortedBy() trust a
    // collection's size while they iterate it, so an entry removed meanwhile would throw.
    actual fun asMap(): Map<K, V> = map.toHashMap()

    internal actual fun forEachEntry(action: (K, V) -> Unit) = map.forEachEntry(action)
}
