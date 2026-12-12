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
@file:OptIn(ExperimentalNativeApi::class, ExperimentalAtomicApi::class)

package com.vitorpamplona.quartz.utils.cache

import com.vitorpamplona.quartz.utils.InternalQuartzApi
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/**
 * The native interners' map: one canonical value per key, each held by a [WeakReference], so an
 * entry lives only as long as something outside the map holds its value. It is what the JVM
 * interners build from a `ConcurrentHashMap` of weak references, over a [StripedHashMap]
 * (lock-free reads, striped writes) because Kotlin/Native ships no concurrent map.
 *
 * Kotlin/Native has no `ReferenceQueue`, so the map cannot learn which entries died. Most keys
 * are seen once (an event scrolls past, a relay url from someone else's list), so dropping a dead
 * entry only when its key comes back would keep every one-off key forever. Instead, an insert that
 * finds the map at [sweepAt] entries sweeps all of it and sets the next sweep at twice what
 * survived. Each sweep then walks no more entries than were inserted since the one before, so it
 * costs O(1) per insert on average, and the map stays within about twice the values the collector
 * has not cleared yet (plus [MIN_SWEEP_SIZE]). A sweep runs on one inserting thread at a time;
 * the others go on.
 */
@InternalQuartzApi
class WeakInternMap<K : Any, V : Any> {
    private val map = StripedHashMap<K, WeakReference<V>>()
    private val sweeping = AtomicBoolean(false)

    /** The size at which the next insert sweeps. Racy on purpose: a stale read only moves a sweep by an insert. */
    @Volatile private var sweepAt = MIN_SWEEP_SIZE

    /** The live value for [key] if there is one, else [value], stored as the canonical one. */
    fun intern(
        key: K,
        value: V,
    ): V {
        map.get(key)?.get()?.let { return it }

        // putIfAbsent lets one writer win a race; a slot whose value was collected is replaced.
        val ref = WeakReference(value)
        while (true) {
            val existing = map.putIfAbsent(key, ref)
            if (existing == null) {
                if (map.size() >= sweepAt) sweep()
                return value
            }
            existing.get()?.let { return it }
            map.remove(key, existing)
        }
    }

    /** The live value for [key], else null. Drops the entry if its value was collected. */
    fun get(key: K): V? {
        val ref = map.get(key) ?: return null
        val value = ref.get()
        if (value == null) map.remove(key, ref)
        return value
    }

    /** Entries in the map, including the ones whose value was collected and not swept yet. */
    fun size(): Int = map.size()

    fun clear() {
        map.clear()
        sweepAt = MIN_SWEEP_SIZE
    }

    /** Removes the entries whose value was collected. Two-argument remove spares a slot re-filled since. */
    private fun sweep() {
        if (!sweeping.compareAndSet(false, true)) return
        try {
            map.forEachEntry { key, ref -> if (ref.get() == null) map.remove(key, ref) }
            sweepAt = maxOf(MIN_SWEEP_SIZE, map.size() * 2)
        } finally {
            sweeping.store(false)
        }
    }

    companion object {
        /** Below this many entries the map never sweeps: a small map costs less than its walks. */
        const val MIN_SWEEP_SIZE = 1_024
    }
}
