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

/**
 * A thread-safe hash map whose compound operations — [getOrPut] and [merge] —
 * apply their update **atomically**, not merely one-lock-per-primitive-op. This
 * is the contract a concurrent producer/consumer pipeline needs: two coroutines
 * racing `getOrPut` on the same key must agree on a single value, and racing
 * `merge` must not lose an increment.
 *
 * commonMain has no `java.util.concurrent.ConcurrentHashMap`, so this is
 * expect/actual, matching the split already used by [com.vitorpamplona.quartz.utils.cache.ConcurrentHashCache]:
 *  - JVM / Android → `ConcurrentHashMap` (lock-free, true atomic `computeIfAbsent` / `merge`).
 *  - Everywhere else (Apple, Linux, web) → the striped-lock table that also backs `LargeCache`
 *    there: O(1) writes, lock-free reads, and a compare-and-set retry loop for the same atomicity.
 *
 * Only the operations callers actually use are exposed — no full [MutableMap]
 * surface — so the non-JVM actual stays small and obviously correct.
 */
expect class ConcurrentMap<K : Any, V : Any>() {
    operator fun get(key: K): V?

    operator fun set(
        key: K,
        value: V,
    )

    /**
     * Atomically return the value for [key], inserting [defaultValue]'s if absent: every caller
     * racing for one key gets the same value. Off the JVM, a caller that loses the race may have
     * run [defaultValue] for a value that is dropped, so it must have no other effect.
     */
    fun getOrPut(
        key: K,
        defaultValue: () -> V,
    ): V

    /**
     * Atomically insert [value] if [key] is absent, else replace the existing
     * value with `remap(existing, value)`. Returns the value now stored. [remap] may run more than
     * once off the JVM, when another write to [key] lands meanwhile.
     */
    fun merge(
        key: K,
        value: V,
        remap: (old: V, new: V) -> V,
    ): V

    /**
     * Removes [key] and returns the value it held, or null when absent.
     *
     * CAUTION: if the removed value owns a lock that callers acquire, removal
     * breaks mutual exclusion — a thread holding the old value's lock and a
     * thread that re-created the entry are no longer excluding each other. Keep
     * such locks in a structure whose identity is stable (see
     * `quartz/plans/2026-08-03-poolrequests-lock-contention.md`).
     */
    fun remove(key: K): V?

    /**
     * Atomically insert [value] only if [key] is absent.
     * Returns the previous value, or null if [value] was inserted.
     */
    fun putIfAbsent(
        key: K,
        value: V,
    ): V?

    /** Atomically remove [key] only while it still maps to [value]. */
    fun remove(
        key: K,
        value: V,
    ): Boolean

    fun clear()

    fun size(): Int

    /** A point-in-time copy of the entries — safe to iterate without holding a lock. */
    fun snapshot(): Map<K, V>

    /**
     * A read-only map to iterate or look up in right away: on JVM/Android the live, weakly
     * consistent map, without copying (iteration never throws while others write, and may or may
     * not see those writes); elsewhere the entries as they stood at the call, which costs a copy.
     * Don't hold it expecting later writes to show up; use [snapshot] when a caller needs a stable
     * copy it can keep.
     */
    fun asMap(): Map<K, V>

    /**
     * Runs [action] on every entry without copying or locking, on any target. Weakly consistent:
     * a write that lands meanwhile, [action]'s own included, may or may not be seen.
     */
    internal fun forEachEntry(action: (K, V) -> Unit)
}
