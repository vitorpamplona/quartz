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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedSerializable
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.EventBuilder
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
 * classpath (by class name on the JVM, `ServiceLoader` on Android, an eagerly initialized hook on
 * Native and the web). Depending on `quartz` brings every module, so every kind parses typed;
 * depending on `quartz-core` alone parses the core kinds typed and the rest as plain [Event]s.
 *
 * On Kotlin/JS a module's code, and with it its hook, loads only once code that runs references
 * the module. An app there that parses a module's kinds without using any of its classes installs
 * it itself, `KindRegistry.install(BuzzKindModule())`; installing a module twice changes nothing.
 *
 * An app's own kinds go in a [KindModule] of its own, or, one kind at a time, through
 * [install] with an [EventBuilder].
 *
 * Reads take no lock: they see an immutable snapshot that [install] replaces.
 */
object KindRegistry {
    private const val PROBE_ID = "0"
    private val NO_KINDS = IntArray(0)
    private val NO_TAGS = arrayOf<Array<String>>()
    private val lock = PlatformLock()

    @Volatile
    private var installed: List<KindModule> = ArrayList(0)

    /** The app's single-kind builders ([install] with a kind), in install order; null until the first. */
    private var singles: ArrayList<SingleKind>? = null

    /** What `EventFactory.factories` holds, which the deprecated map hands over on every write; null until then. */
    private var legacy: Map<Int, EventBuilder>? = null

    @Volatile
    private var table: KindTable = KindTable()

    @Volatile
    private var derived: Derived? = null

    @Volatile
    private var probed: Probed? = null

    @Volatile
    private var codecs: Array<JsonCodec<*>>? = null

    // After every field above: install() reads them.
    init {
        val modules = ArrayList<KindModule>()
        modules.add(CoreKindModule())
        modules.addAll(discoverKindModules())
        install(modules)
    }

    /** The installed modules, in install order. */
    val modules: List<KindModule> get() = installed

    /**
     * Adds [module]'s kinds. A module of a class already installed is ignored, and so is a kind
     * another module already owns (the first owner keeps it; Quartz's own modules never collide,
     * which `KindRegistryTest` checks).
     */
    fun install(module: KindModule) = install(ArrayList<KindModule>(1).apply { add(module) })

    /**
     * Adds [builder] as the class of [kind], for an app's own kind that needs no [KindModule] of
     * its own. A module's kinds come first: a kind an installed module owns keeps its class, even
     * when the module installs later (on Kotlin/JS, once its code loads), and for a kind modules
     * only [KindModule.claims], [builder] builds what no claimant takes. A kind an earlier call
     * already took keeps that builder. Both are logged and ignored.
     *
     * The replacement for `EventFactory.factories`, whose entries the registry still reads, after
     * these.
     */
    fun install(
        kind: Int,
        builder: EventBuilder,
    ) {
        lock.withLock {
            val all = singles
            if (all != null) {
                for (single in all) {
                    if (single.kind == kind) {
                        Log.w("KindRegistry") { "Kind $kind already has an installed builder; this one is ignored" }
                        return
                    }
                }
            }
            val next = ArrayList<SingleKind>((all?.size ?: 0) + 1)
            if (all != null) next.addAll(all)
            next.add(SingleKind(kind, builder))
            singles = next
            rebuild(installed)
        }
    }

    /** `EventFactory.factories` after a write: its builders, below the modules' and [install]'s. */
    internal fun replaceLegacyBuilders(builders: Map<Int, EventBuilder>) {
        lock.withLock {
            legacy = builders
            rebuild(installed)
        }
    }

    // The setup below runs before an app's first parse, so it calls no stdlib collection function
    // that isn't inlined: `listOf`, `plus` and `sortedWith` load the stdlib's `CollectionsKt` and
    // `ArraysKt` facades (0.9 MB of classes, about 10 ms in a fresh JVM) that the first parse
    // doesn't otherwise load, and androidx's `IntObjectMap` another 5 ms of classes.
    private fun install(modules: List<KindModule>) {
        lock.withLock {
            val known = HashSet<Any>()
            for (module in installed) known.add(moduleIdentity(module))
            val added = ArrayList<KindModule>(modules.size)
            for (module in modules) if (known.add(moduleIdentity(module))) added.add(module)
            if (added.isEmpty()) return
            insertionSort(added, ByName)
            val all = ArrayList<KindModule>(installed.size + added.size)
            all.addAll(installed)
            all.addAll(added)
            rebuild(all)
        }
    }

    /** Swaps in the table for [modules] and the app's builders. Call it holding [lock]. */
    private fun rebuild(modules: List<KindModule>) {
        table = buildTable(modules, singles, legacy)
        codecs = null
        installed = modules
        derived = null
        probed = null
    }

    private fun buildTable(
        modules: List<KindModule>,
        singles: List<SingleKind>?,
        legacy: Map<Int, EventBuilder>?,
    ): KindTable {
        val table = KindTable()
        for (module in modules) {
            for (kind in module.kinds) {
                val existing = table[kind]
                if (existing == null) {
                    table[kind] = module
                } else {
                    Log.w("KindRegistry") { "Kind $kind is owned by ${moduleName(existing)}; ${moduleName(module)} is ignored for it" }
                }
            }
        }
        // The app's builders fill the kinds no module owns, before the claims wrap them as owners.
        if (singles != null) {
            for (single in singles) {
                val existing = table[single.kind]
                if (existing == null) {
                    table[single.kind] = single
                } else {
                    Log.w("KindRegistry") { "Kind ${single.kind} is owned by ${moduleName(existing)}; the builder installed for it is ignored" }
                }
            }
        }
        // Silently, as `EventFactory.create` only fell back to them.
        legacy?.forEach { (kind, builder) ->
            if (table[kind] == null) table[kind] = SingleKind(kind, builder)
        }
        var claims: HashMap<Int, ArrayList<KindModule>>? = null
        for (module in modules) {
            for (kind in module.claims) {
                val all = claims ?: HashMap<Int, ArrayList<KindModule>>().also { claims = it }
                (all[kind] ?: ArrayList<KindModule>().also { all[kind] = it }).add(module)
            }
        }
        claims?.forEach { (kind, claimants) ->
            insertionSort(claimants, ClaimOrder(kind))
            table[kind] = Claimed(table[kind], claimants.toTypedArray())
        }
        return table
    }

    /**
     * A kind other modules claim: tries each claimant in order, then the owner, if there is one.
     * It stands in the table where the owner would, so [build] makes one call for every kind and
     * has no branch of its own that shared kinds take. (A branch an event stream rarely takes is
     * one HotSpot compiles out; the first event that takes it throws the compiled parser away.)
     */
    private class Claimed(
        private val owner: KindModule?,
        private val claimants: Array<KindModule>,
    ) : KindModule {
        override val kinds: IntArray get() = NO_KINDS

        override fun create(
            id: HexKey,
            pubKey: HexKey,
            createdAt: Long,
            kind: Int,
            tags: TagArray,
            content: String,
            sig: HexKey,
        ): Event? {
            for (i in claimants.indices) {
                val claimed = claimants[i].claim(id, pubKey, createdAt, kind, tags, content, sig)
                if (claimed != null) return claimed
            }
            return owner?.create(id, pubKey, createdAt, kind, tags, content, sig)
        }

        override fun probe(kind: Int): Event? {
            for (i in claimants.indices) {
                val probed = claimants[i].probe(kind)
                if (probed != null) return probed
            }
            return owner?.probe(kind)
        }

        override fun indexableFields(event: Event): IndexableFields? {
            for (i in claimants.indices) {
                claimants[i].indexableFields(event)?.let { return it }
            }
            return owner?.indexableFields(event)
        }
    }

    /**
     * One kind an app [install]ed with an [EventBuilder], or one of `EventFactory.factories`. It
     * stands in the table as a module would, so [build] has no branch of its own for app kinds.
     * It is never in [modules].
     */
    private class SingleKind(
        val kind: Int,
        private val builder: EventBuilder,
    ) : KindModule {
        override val kinds: IntArray get() = NO_KINDS

        override fun create(
            id: HexKey,
            pubKey: HexKey,
            createdAt: Long,
            kind: Int,
            tags: TagArray,
            content: String,
            sig: HexKey,
        ): Event = builder.build(id, pubKey, createdAt, tags, content, sig)

        /**
         * The tagless event, as [KindRegistry.probe] would build, except that a builder that
         * can't build one (an app's class that requires a tag) answers as a plain [Event] instead
         * of failing [searchableKinds] and [contentFormats] for every kind.
         */
        override fun probe(kind: Int): Event =
            try {
                builder.build(PROBE_ID, PROBE_ID, 0L, NO_TAGS, "", "")
            } catch (e: Exception) {
                Log.w("KindRegistry", "The builder installed for kind $kind can't build a tagless event", e)
                Event(PROBE_ID, PROBE_ID, 0L, kind, NO_TAGS, "", "")
            }
    }

    /** Sorts a handful of modules in place, stably. */
    private fun insertionSort(
        list: MutableList<KindModule>,
        order: Comparator<KindModule>,
    ) {
        for (i in 1 until list.size) {
            val item = list[i]
            var j = i - 1
            while (j >= 0 && order.compare(list[j], item) > 0) {
                list[j + 1] = list[j]
                j--
            }
            list[j + 1] = item
        }
    }

    /**
     * The claimants of one kind, by [KindModule.claimOrder], then class name. A class rather than
     * `compareBy`'s lambdas, which the JVM would spin up at setup.
     */
    private class ClaimOrder(
        private val kind: Int,
    ) : Comparator<KindModule> {
        override fun compare(
            a: KindModule,
            b: KindModule,
        ): Int {
            val byOrder = a.claimOrder(kind).compareTo(b.claimOrder(kind))
            return if (byOrder != 0) byOrder else moduleName(a).compareTo(moduleName(b))
        }
    }

    /** Orders modules by class name, which is the order they install in. */
    private object ByName : Comparator<KindModule> {
        override fun compare(
            a: KindModule,
            b: KindModule,
        ): Int = moduleName(a).compareTo(moduleName(b))
    }

    /**
     * Kind to the module that builds it, read for every event [build]s: a page of 16 slots for
     * each run of 16 kinds that has one, so a lookup is two array reads with no loop and no
     * branch a known kind can take differently. androidx's `IntObjectMap.get` is past HotSpot's
     * size limit for inlining a hot method, so each event paid a call into it. The 4,096 page
     * slots cover kinds 0 to 65535, NIP-01's range; any other kind an app installs is in [outside].
     * Filled before it is published, never after.
     */
    private class KindTable {
        private val pages = arrayOfNulls<Array<KindModule?>>(PAGES)
        private var outside: HashMap<Int, KindModule>? = null

        /** How many kinds it holds. */
        var size = 0
            private set

        operator fun get(kind: Int): KindModule? {
            if (kind ushr 16 == 0) {
                val page = pages[kind ushr 4] ?: return null
                return page[kind and 15]
            }
            return outside?.get(kind)
        }

        operator fun set(
            kind: Int,
            module: KindModule,
        ) {
            if (kind ushr 16 == 0) {
                val page = pages[kind ushr 4] ?: arrayOfNulls<KindModule>(16).also { pages[kind ushr 4] = it }
                if (page[kind and 15] == null) size++
                page[kind and 15] = module
            } else {
                val map = outside ?: HashMap<Int, KindModule>().also { outside = it }
                if (map.put(kind, module) == null) size++
            }
        }

        /** Every kind it holds, ascending. */
        fun sortedKinds(): IntArray {
            val kinds = IntArray(size)
            var i = 0
            for (p in pages.indices) {
                val page = pages[p] ?: continue
                for (slot in page.indices) {
                    if (page[slot] != null) kinds[i++] = (p shl 4) or slot
                }
            }
            outside?.keys?.forEach { kinds[i++] = it }
            kinds.sort()
            return kinds
        }

        private companion object {
            const val PAGES = 65536 / 16
        }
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
    fun builds(kind: Int): Boolean = table[kind] != null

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
    ): Event? = table[kind]?.create(id, pubKey, createdAt, kind, tags, content, sig)

    /**
     * The class [kind] answers as when asked about the kind rather than an event: a module's
     * [KindModule.probe] when one names it, else the tagless event. Null when no module knows
     * [kind].
     */
    fun probe(kind: Int): Event? {
        val module = table[kind] ?: return null
        return module.probe(kind) ?: build(PROBE_ID, PROBE_ID, 0L, kind, emptyArray(), "", "")
    }

    /**
     * The NIP-50 fields [event] splits into: from its kind's claimants and owner first, then from
     * any installed module with a branch for its class (an event built outside the registry).
     * Null when no module has one; [SearchFieldExtractor] then indexes its whole
     * `indexableContent()`.
     */
    fun indexableFields(event: Event): IndexableFields? {
        table[event.kind]?.indexableFields(event)?.let { return it }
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
    val searchableKinds: List<Int> get() = probed().searchable

    /** The [ContentFormat] each kind's [probe] declares, for the kinds that declare one, by kind. */
    val contentFormats: Map<Int, ContentFormat> get() = probed().contentFormats

    /** What the modules' tables say, gathered the first time one is asked for. */
    private class Derived(
        val kinds: IntArray,
        val names: Map<Int, KindName>,
        val subjectReaders: Map<Int, KindModule>,
    )

    /**
     * What each kind's [probe] says. Kept apart from [Derived]: building one event of every kind
     * loads every event class (about 500) and runs each module's `create` on kinds a parser
     * rarely sees, which makes HotSpot recompile it, so an app asking for [names] or
     * [subjects] shouldn't pay for it.
     */
    private class Probed(
        val searchable: List<Int>,
        val contentFormats: Map<Int, ContentFormat>,
    )

    private fun derived(): Derived {
        derived?.let { return it }
        // Sorted here, not at setup: `IntArray.sort` loads `ArraysKt` and spins up the JDK's sorting lambdas.
        val kinds = table.sortedKinds()
        val names = LinkedHashMap<Int, KindName>()
        installed
            .flatMap { it.names.entries }
            .sortedBy { it.key }
            .forEach { if (it.key !in names) names[it.key] = it.value }
        val subjectReaders = HashMap<Int, KindModule>()
        installed.forEach { module ->
            module.subjectKinds.forEach { kind -> if (kind !in subjectReaders) subjectReaders[kind] = module }
        }
        val sortedReaders = LinkedHashMap<Int, KindModule>()
        subjectReaders.keys.sorted().forEach { sortedReaders[it] = subjectReaders.getValue(it) }
        return Derived(kinds, names, sortedReaders).also { derived = it }
    }

    private fun probed(): Probed {
        probed?.let { return it }
        val searchable = ArrayList<Int>()
        val formats = LinkedHashMap<Int, ContentFormat>()
        derived().kinds.forEach { kind ->
            val probe = probe(kind)
            if (probe is SearchableEvent) searchable.add(kind)
            (probe as? FormattedContentEvent)?.contentFormat()?.let { formats[kind] = it }
        }
        return Probed(searchable, formats).also { probed = it }
    }
}

/** Quartz's [KindModule]s on the classpath: looked up by class name on the JVM, `ServiceLoader` on Android, none elsewhere (they install themselves). */
internal expect fun discoverKindModules(): List<KindModule>
