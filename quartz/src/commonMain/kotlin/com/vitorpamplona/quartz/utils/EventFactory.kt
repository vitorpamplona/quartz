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
@file:Suppress("UNCHECKED_CAST")

package com.vitorpamplona.quartz.utils

import com.vitorpamplona.quartz.kinds.AllKinds
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlin.concurrent.Volatile

/**
 * Builds the class of one kind from an event's fields, for [KindRegistry.install] of a single
 * kind: `KindRegistry.install(MyEvent.KIND) { id, pubKey, createdAt, tags, content, sig -> MyEvent(…) }`.
 */
fun interface EventBuilder {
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
 * are snapshots: mutating them does not write through. Each new snapshot goes to [published],
 * still under the lock, so whoever reads it sees the writes in order.
 */
private abstract class CopyOnWriteMap<K, V> : MutableMap<K, V> {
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
            published(next)
            result
        }

    protected abstract fun published(snapshot: Map<K, V>)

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
 * every installed [KindModule]: by default every Quartz package's ([AllKinds]), or only those an
 * app installs when it opts out ([com.vitorpamplona.quartz.kinds.KindAutoInstall]).
 */
class EventFactory {
    companion object {
        /**
         * Builders for kinds no installed [KindModule] knows, registered by the app. Safe to read
         * from any thread while another registers (copy-on-write).
         *
         * Replaced by [KindRegistry.install] with a kind and an [EventBuilder]. Until it goes, the
         * map still works as it did: every write hands its entries to the registry, which builds
         * them for the kinds no module owns and no [KindRegistry.install] took, and [create],
         * [isKnownKind] and [probe] see them through the registry. Removing an entry stops it
         * building. What changed is only where they show: the registry's [KindRegistry.kinds]
         * and [KindRegistry.searchableKinds] now list a builder's kind too.
         */
        @Deprecated(
            "Use KindRegistry.install(kind, builder) instead. Removed in 3.0.0.",
            ReplaceWith("KindRegistry.install(kind, builder)", "com.vitorpamplona.quartz.kinds.KindRegistry"),
        )
        val factories: MutableMap<Int, EventBuilder> =
            object : CopyOnWriteMap<Int, EventBuilder>() {
                override fun published(snapshot: Map<Int, EventBuilder>) = KindRegistry.replaceLegacyBuilders(snapshot)
            }

        /** The typed class of [kind] from the installed modules, or a plain [Event] when none knows it. */
        fun <T : Event> create(
            id: HexKey,
            pubKey: HexKey,
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
            sig: HexKey,
        ): T = (KindRegistry.build(id, pubKey, createdAt, kind, tags, content, sig) ?: Event(id, pubKey, createdAt, kind, tags, content, sig)) as T

        /**
         * True when [kind] maps to a typed event class: an installed [KindModule]'s or an app's
         * builder ([KindRegistry.install]). Unknown kinds are parsed as a bare [Event].
         *
         * Used to decide whether a repost's inner (boosted) kind is something an app can parse
         * and render at all, once per repost in a feed: two array reads, no probe event.
         */
        fun isKnownKind(kind: Int): Boolean = KindRegistry.builds(kind)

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
         * module that owns such a kind names that class in [KindModule.probe]: Mostro's 38384,
         * 38385 and 38386, RoboSats' 31986, the Kanban board and card on 30301 and 30302, Open
         * Markets' 30405 and 30406, the Podcasting-2.0 episode on 30054, drss.io's 30100, 30101,
         * 30102, 30104 and 31985, and llama.garden's 30099 and 30103.
         *
         * The id is non-blank so kinds that lazily hash a missing id (NIP-17 chat) skip that work:
         * only the runtime type matters here.
         */
        fun probe(kind: Int): Event = KindRegistry.probe(kind) ?: create(PROBE_ID, PROBE_ID, 0L, kind, emptyArray(), "", "")

        private const val PROBE_ID = "0"
    }
}
