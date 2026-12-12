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
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicArray
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/**
 * Kotlin/Native's stand-in for the JVM's `String.intern()`: one shared instance per distinct string,
 * held **weakly**, so a string leaves the pool once nothing else holds it, as ART's and HotSpot's
 * intern tables let it.
 *
 * A [WeakInternMap] cannot do this: its key is the string itself, and a key is held strongly.
 * So this is its own chained table, keyed by hash, whose nodes hold only a [WeakReference]. It has
 * [StripedHashMap]'s shape: reads walk immutable chains with no lock, and a write locks the
 * stripe of its bucket, which is a function of the hash because [STRIPES] divides every capacity.
 *
 * With no reference queue, dead nodes are cleared by a rebuild: an insert that finds [count] at
 * [rebuildAt] takes every stripe and rebuilds the table from the live strings, sized to twice
 * them, then sets the next rebuild at twice the survivors. That is both the sweep and the resize,
 * so the table shrinks when strings die and its walk costs O(1) per insert on average.
 */
@InternalQuartzApi
class WeakStringPool {
    /** Immutable, so a reader walking a chain never sees it change. */
    private class Node(
        val hash: Int,
        val ref: WeakReference<String>,
        val next: Node?,
    )

    private val locks = Array(STRIPES) { PlatformLock() }

    @Volatile private var table = AtomicArray<Node?>(INITIAL_CAPACITY) { null }

    /** Nodes in [table], live or dead. */
    private val count = AtomicInt(0)

    /** Racy on purpose: a stale read only moves a rebuild by an insert. */
    @Volatile private var rebuildAt = MIN_REBUILD_SIZE

    private fun lockFor(hash: Int) = locks[hash and (STRIPES - 1)]

    /** The pooled instance equal to [value], or [value] itself, now pooled. */
    fun intern(value: String): String {
        val hash = spread(value.hashCode())
        find(table, hash, value)?.let { return it }

        var nodes = 0
        var pooled: String = value
        lockFor(hash).withLock {
            // Stable while a stripe is held: a rebuild takes every stripe.
            val current = table
            val existing = find(current, hash, value)
            if (existing != null) {
                pooled = existing
            } else {
                val index = hash and (current.size - 1)
                current.storeAt(index, Node(hash, WeakReference(value), current.loadAt(index)))
                nodes = count.fetchAndAdd(1) + 1
            }
        }
        if (nodes >= rebuildAt) rebuild()
        return pooled
    }

    /** Nodes in the pool, including the ones whose string was collected and not swept yet. */
    fun size(): Int = count.load()

    private fun find(
        current: AtomicArray<Node?>,
        hash: Int,
        value: String,
    ): String? {
        var node = current.loadAt(hash and (current.size - 1))
        while (node != null) {
            if (node.hash == hash) {
                val candidate = node.ref.get()
                if (candidate == value) return candidate
            }
            node = node.next
        }
        return null
    }

    /** Drops the collected strings and re-sizes the table to the live ones. Under every stripe lock. */
    private fun rebuild() {
        lockAll()
        try {
            // Another inserter may have rebuilt it while this one waited for the locks.
            if (count.load() < rebuildAt) return
            val old = table
            var live = 0
            for (index in 0 until old.size) {
                var node = old.loadAt(index)
                while (node != null) {
                    if (node.ref.get() != null) live++
                    node = node.next
                }
            }

            var capacity = INITIAL_CAPACITY
            while (capacity < live * 2 && capacity < MAX_CAPACITY) capacity = capacity shl 1

            // Nodes are rebuilt rather than relinked, so a reader still on the old table walks it safely.
            val next = AtomicArray<Node?>(capacity) { null }
            for (index in 0 until old.size) {
                var node = old.loadAt(index)
                while (node != null) {
                    if (node.ref.get() != null) {
                        val target = node.hash and (capacity - 1)
                        next.storeAt(target, Node(node.hash, node.ref, next.loadAt(target)))
                    }
                    node = node.next
                }
            }
            table = next
            count.store(live)
            rebuildAt = maxOf(MIN_REBUILD_SIZE, live * 2)
        } finally {
            unlockAll()
        }
    }

    /** Always in index order, and only from a thread holding no stripe lock. */
    private fun lockAll() {
        for (lock in locks) lock.lock()
    }

    private fun unlockAll() {
        for (index in locks.indices.reversed()) locks[index].unlock()
    }

    companion object {
        /** As in [StripedHashMap]: a write holds its stripe for a few nanoseconds. */
        private const val STRIPES = 16

        /** Never below [STRIPES], so the stripe stays a function of the bucket. */
        private const val INITIAL_CAPACITY = 256

        private const val MAX_CAPACITY = 1 shl 30

        /** Below this many nodes the pool never rebuilds: a small table costs less than its walks. */
        const val MIN_REBUILD_SIZE = 1_024

        /** Spreads the high bits down, so that both the bucket and the stripe see entropy. */
        private fun spread(hash: Int) = hash xor (hash ushr 16)
    }
}
