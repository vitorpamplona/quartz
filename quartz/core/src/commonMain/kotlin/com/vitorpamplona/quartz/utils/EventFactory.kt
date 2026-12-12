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
@file:Suppress("DEPRECATION", "UNCHECKED_CAST")

package com.vitorpamplona.quartz.utils

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlin.concurrent.Volatile

interface EventBuilder {
    fun build(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        tags: Array<Array<String>>,
        content: String,
        sig: HexKey,
    ): Event
}

/**
 * A [MutableMap] for a registry written rarely (at startup) and read from every thread: reads see
 * an immutable snapshot with no lock, writes swap in a new snapshot under a lock. A plain HashMap
 * written while relay threads read it can be corrupted mid-resize. The key, value and entry views
 * are snapshots: mutating them does not write through.
 */
private class CopyOnWriteMap<K, V> : MutableMap<K, V> {
    @Volatile
    private var snapshot: Map<K, V> = emptyMap()
    private val lock = PlatformLock()

    override val size: Int get() = snapshot.size

    override fun isEmpty(): Boolean = snapshot.isEmpty()

    override fun containsKey(key: K): Boolean = snapshot.containsKey(key)

    override fun containsValue(value: V): Boolean = snapshot.containsValue(value)

    override fun get(key: K): V? = snapshot[key]

    override val keys: MutableSet<K> get() = snapshot.keys.toMutableSet()

    override val values: MutableCollection<V> get() = snapshot.values.toMutableList()

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = snapshot.toMutableMap().entries

    private inline fun <R> write(change: (LinkedHashMap<K, V>) -> R): R =
        lock.withLock {
            val next = LinkedHashMap(snapshot)
            val result = change(next)
            snapshot = next
            result
        }

    override fun put(
        key: K,
        value: V,
    ): V? = write { it.put(key, value) }

    override fun remove(key: K): V? = write { it.remove(key) }

    override fun putAll(from: Map<out K, V>) = write { it.putAll(from) }

    override fun clear() = write { it.clear() }
}

/**
 * Turns an event's fields into its typed class. The classes come from [KindRegistry], which holds
 * every installed [KindModule]: each Quartz module on the classpath, plus any an app installs.
 */
class EventFactory {
    companion object {
        /**
         * Builders for kinds no installed [KindModule] knows, registered by the app. Safe to read
         * from any thread while another registers (copy-on-write). [KindRegistry.install] does the
         * same for a whole module of kinds.
         */
        val factories: MutableMap<Int, EventBuilder> = CopyOnWriteMap()

        fun <T : Event> create(
            id: HexKey,
            pubKey: HexKey,
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
            sig: HexKey,
        ): T =
            (
                KindRegistry.build(id, pubKey, createdAt, kind, tags, content, sig)
                    // isEmpty first: nothing registered is the norm, and the lookup boxes the kind.
                    ?: (if (factories.isEmpty()) null else factories[kind])?.build(id, pubKey, createdAt, tags, content, sig)
                    ?: Event(id, pubKey, createdAt, kind, tags, content, sig)
            ) as T

        /**
         * True when [kind] maps to a typed event class: an installed [KindModule]'s or a
         * registered [factories] builder. Unknown kinds are parsed as a bare [Event].
         *
         * Used to decide whether a repost's inner (boosted) kind is something an app can parse
         * and render at all, once per repost in a feed: a map lookup, no probe event.
         */
        fun isKnownKind(kind: Int): Boolean = KindRegistry.builds(kind) || kind in factories

        /**
         * A tagless, contentless instance of [kind], for questions asked of a kind rather than of
         * an event: does it have a typed class ([isKnownKind]), is it searchable (the stores'
         * reindex pre-filters, `SearchableKinds`)?
         *
         * For most kinds that is just [create] with no tags. It is not for kinds whose class is
         * chosen by tags, where a tagless event can land on a different class than the kind's
         * real events: kind 38000 with no tags is an `UnrecognizedKind38000Event` (junk,
         * unsearchable), yet every typed shape of it (mint recommendation, ballot, prediction
         * market) is a searchable, renderable class, so it answers as its primary class. The
         * module that owns such a kind names that class in [KindModule.probe].
         *
         * The id is non-blank so kinds that lazily hash a missing id (NIP-17 chat) skip that work:
         * only the runtime type matters here.
         */
        fun probe(kind: Int): Event = KindRegistry.probe(kind) ?: create(PROBE_ID, PROBE_ID, 0L, kind, emptyArray(), "", "")

        private const val PROBE_ID = "0"
    }
}
