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

import androidx.collection.IntObjectMap
import androidx.collection.MutableIntObjectMap
import androidx.collection.mutableIntObjectMapOf
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedSerializable
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlin.concurrent.Volatile
import kotlin.reflect.KClass

/**
 * Every event kind the running program can build a class for, gathered from the [KindModule]s it
 * holds. `EventFactory`, [KindNames], [ContentFormats] and `SearchableKinds` are views of it.
 *
 * Quartz's modules install themselves: [CoreKindModule] always, the others when they are on the
 * classpath (`ServiceLoader` on the JVM and Android, an eagerly initialized hook on Native and
 * the web). Depending on `quartz` brings every module, so every kind parses typed; depending on
 * `quartz-core` alone parses the core kinds typed and the rest as plain [Event]s.
 *
 * On Kotlin/JS a module's code, and with it its hook, loads only once code that runs references
 * the module. An app there that parses a module's kinds without using any of its classes installs
 * it itself, `KindRegistry.install(BuzzKindModule())`; installing a module twice changes nothing.
 *
 * Reads take no lock: they see an immutable snapshot that [install] replaces.
 */
object KindRegistry {
    private class Entry(
        val owner: KindModule?,
        val claimants: Array<KindModule>,
    )

    private const val PROBE_ID = "0"
    private val NO_CLAIMANTS = emptyArray<KindModule>()
    private val lock = PlatformLock()

    @Volatile
    private var installed: List<KindModule> = emptyList()

    @Volatile
    private var table: IntObjectMap<Entry> = mutableIntObjectMapOf()

    @Volatile
    private var derived: Derived? = null

    @Volatile
    private var codecs: Array<JsonCodec<*>>? = null

    // After every field above: install() reads them.
    init {
        install(listOf(CoreKindModule()) + discoverKindModules())
    }

    /** The installed modules, in install order. */
    val modules: List<KindModule> get() = installed

    /**
     * Adds [module]'s kinds. A module of a class already installed is ignored, and so is a kind
     * another module already owns (the first owner keeps it; Quartz's own modules never collide,
     * which `KindRegistryTest` checks).
     */
    fun install(module: KindModule) = install(listOf(module))

    private fun install(modules: List<KindModule>) {
        lock.withLock {
            val known = installed.mapTo(HashSet()) { moduleIdentity(it) }
            val added = modules.filter { known.add(moduleIdentity(it)) }.sortedBy { moduleName(it) }
            if (added.isEmpty()) return
            val all = installed + added
            table = buildTable(all)
            codecs = null
            installed = all
            derived = null
        }
    }

    private fun buildTable(modules: List<KindModule>): IntObjectMap<Entry> {
        val owners = mutableIntObjectMapOf<KindModule>()
        val claimants = mutableIntObjectMapOf<MutableList<KindModule>>()
        modules.forEach { module ->
            module.kinds.forEach { kind ->
                val existing = owners[kind]
                if (existing == null) {
                    owners[kind] = module
                } else {
                    Log.w("KindRegistry") { "Kind $kind is owned by ${moduleName(existing)}; ${moduleName(module)} is ignored for it" }
                }
            }
            module.claims.forEach { kind ->
                claimants.getOrPut(kind) { mutableListOf() }.add(module)
            }
        }
        val table = MutableIntObjectMap<Entry>(owners.size + claimants.size)
        owners.forEach { kind, owner ->
            val claims = claimants[kind]?.sortedWith(compareBy({ it.claimOrder(kind) }, { moduleName(it) }))
            table[kind] = Entry(owner, claims?.toTypedArray() ?: NO_CLAIMANTS)
        }
        claimants.forEach { kind, claims ->
            if (kind !in owners) {
                table[kind] = Entry(null, claims.sortedWith(compareBy({ it.claimOrder(kind) }, { moduleName(it) })).toTypedArray())
            }
        }
        return table
    }

    /** Every installed module's codecs, gathered the first time one is asked for, not at install. */
    private fun codecs(): Array<JsonCodec<*>> =
        codecs ?: lock.withLock {
            codecs ?: installed.flatMap { it.jsonCodecs }.toTypedArray().also { codecs = it }
        }

    /** The installed codec for exactly [type], or null when no installed module has one. */
    fun jsonCodec(type: KClass<*>): JsonCodec<*>? {
        val all = codecs()
        for (i in all.indices) {
            if (all[i].type == type) return all[i]
        }
        return null
    }

    /** The first installed codec whose type [value] is an instance of, or null. */
    fun jsonCodecOf(value: OptimizedSerializable): JsonCodec<*>? {
        val all = codecs()
        for (i in all.indices) {
            if (all[i].type.isInstance(value)) return all[i]
        }
        return null
    }

    /** True when an installed module builds a class for [kind]. */
    fun builds(kind: Int): Boolean = kind in table

    /**
     * The typed event for [kind]: the first claimant whose shape [tags] fit, else the owner's
     * class. Null when no installed module knows [kind].
     */
    fun build(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? {
        val entry = table[kind] ?: return null
        val claimants = entry.claimants
        for (i in claimants.indices) {
            val claimed = claimants[i].claim(id, pubKey, createdAt, kind, tags, content, sig)
            if (claimed != null) return claimed
        }
        return entry.owner?.create(id, pubKey, createdAt, kind, tags, content, sig)
    }

    /**
     * The class [kind] answers as when asked about the kind rather than an event: a module's
     * [KindModule.probe] when one names it, else the tagless event. Null when no module knows
     * [kind].
     */
    fun probe(kind: Int): Event? {
        val entry = table[kind] ?: return null
        val claimants = entry.claimants
        for (i in claimants.indices) {
            val probed = claimants[i].probe(kind)
            if (probed != null) return probed
        }
        return entry.owner?.probe(kind) ?: build(PROBE_ID, PROBE_ID, 0L, kind, emptyArray(), "", "")
    }

    /**
     * The NIP-50 fields [event] splits into: from its kind's claimants and owner first, then from
     * any installed module with a branch for its class (an event built outside the registry).
     * Null when no module has one; [SearchFieldExtractor] then indexes its whole
     * `indexableContent()`.
     */
    fun indexableFields(event: Event): IndexableFields? {
        val entry = table[event.kind]
        if (entry != null) {
            val claimants = entry.claimants
            for (i in claimants.indices) {
                claimants[i].indexableFields(event)?.let { return it }
            }
            entry.owner?.indexableFields(event)?.let { return it }
        }
        val all = installed
        for (i in all.indices) {
            all[i].indexableFields(event)?.let { return it }
        }
        return null
    }

    /** What [event] nominates as its subject, from the module that reads its kind; null for any other kind. */
    fun subjects(event: Event): SubjectReferences? = derived().subjectReaders[event.kind]?.subjects(event)

    /** Every kind [subjects] reads, ascending. */
    val subjectKinds: Set<Int> get() = derived().subjectReaders.keys

    /** Every kind an installed module builds, ascending. */
    val kinds: IntArray get() = derived().kinds

    /** Every installed module's labels, by kind, ascending. */
    val names: Map<Int, KindName> get() = derived().names

    /** The kinds whose [probe] is a [SearchableEvent], ascending. */
    val searchableKinds: List<Int> get() = derived().searchable

    /** The [ContentFormat] each kind's [probe] declares, for the kinds that declare one, by kind. */
    val contentFormats: Map<Int, ContentFormat> get() = derived().contentFormats

    private class Derived(
        val kinds: IntArray,
        val names: Map<Int, KindName>,
        val searchable: List<Int>,
        val contentFormats: Map<Int, ContentFormat>,
        val subjectReaders: Map<Int, KindModule>,
    )

    private fun derived(): Derived {
        derived?.let { return it }
        val snapshot = table
        val kinds = IntArray(snapshot.size)
        var i = 0
        snapshot.forEachKey { kinds[i++] = it }
        kinds.sort()
        val names = LinkedHashMap<Int, KindName>()
        installed
            .flatMap { it.names.entries }
            .sortedBy { it.key }
            .forEach { if (it.key !in names) names[it.key] = it.value }
        val searchable = ArrayList<Int>()
        val formats = LinkedHashMap<Int, ContentFormat>()
        kinds.forEach { kind ->
            val probe = probe(kind)
            if (probe is SearchableEvent) searchable.add(kind)
            (probe as? FormattedContentEvent)?.contentFormat()?.let { formats[kind] = it }
        }
        val subjectReaders = HashMap<Int, KindModule>()
        installed.forEach { module ->
            module.subjectKinds.forEach { kind -> if (kind !in subjectReaders) subjectReaders[kind] = module }
        }
        val sortedReaders = LinkedHashMap<Int, KindModule>()
        subjectReaders.keys.sorted().forEach { sortedReaders[it] = subjectReaders.getValue(it) }
        return Derived(kinds, names, searchable, formats, sortedReaders).also { derived = it }
    }
}

/** The [KindModule]s on the classpath that announce themselves: `ServiceLoader` on the JVM and Android, none elsewhere (they install themselves). */
internal expect fun discoverKindModules(): List<KindModule>
