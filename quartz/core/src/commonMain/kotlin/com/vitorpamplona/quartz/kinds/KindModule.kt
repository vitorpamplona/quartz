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
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds one part of Quartz (or an app) knows how to build, installed into
 * [KindRegistry]. Every Quartz module ships one ([CoreKindModule], [NipsKindModule], …), and the
 * registry finds them on its own: by class name on the JVM, `ServiceLoader` on Android, an
 * eagerly initialized hook on Native and the web (on Kotlin/JS once the module's code loads: see
 * [KindRegistry]). An app adds its own kinds with [KindRegistry.install].
 *
 * A kind has one owner, whose [create] builds its class. A kind other apps reuse (30078, 38000,
 * 30100 and others) can also be [claims]ed: a claimant's [claim] builds its class when the tags
 * are its shape and answers null otherwise. Claims are tried in [claimOrder] before the owner.
 *
 * [create] and [claim] are `when`s over the module's kinds rather than one object per kind, so
 * installing a module allocates nothing per kind and the dispatch compiles the way
 * `EventFactory`'s single `when` did.
 */
interface KindModule {
    /** The kinds whose class this module owns. [create] answers each of them with a non-null event. */
    val kinds: IntArray

    /** Kinds another module owns where [claim] builds this module's class for some tags. */
    val claims: IntArray get() = EMPTY

    /** Among the modules claiming [kind], lower goes first; ties go by class name. */
    fun claimOrder(kind: Int): Int = 0

    /** The event for one of [kinds], or null for any other kind. */
    fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event?

    /** This module's class for a kind in [claims] when [tags] and [content] are its shape, else null. */
    fun claim(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? = null

    /**
     * The class [kind] answers as when asked about the kind rather than an event
     * ([KindRegistry.probe]), when that is not what [create] builds with no tags: a tag-chosen
     * kind's primary class instead of its `UnrecognizedKind…Event`.
     */
    fun probe(kind: Int): Event? = null

    /**
     * The fields [event] splits into for NIP-50 search when it is one of this module's searchable
     * classes, else null. Each branch splits exactly what the class's `indexableContent()` joins;
     * a searchable class with no branch here falls back to that whole text in the body tier. See
     * [SearchFieldExtractor], which asks [KindRegistry.indexableFields].
     */
    fun indexableFields(event: Event): IndexableFields? = null

    /** The kinds whose subjects [subjects] reads. */
    val subjectKinds: IntArray get() = EMPTY

    /**
     * The records [event] nominates as what it is about ([SubjectReferences]) when its kind is in
     * [subjectKinds], else null. Reads the kind and tags only, never the runtime class, so a plain
     * [Event] gives the same answer.
     */
    fun subjects(event: Event): SubjectReferences? = null

    /**
     * English labels and defining NIPs of this module's kinds, for [KindNames]. Build it on first
     * use, in a private holder `object` rather than `by lazy`: the JVM spins up a class for a
     * `lazy`'s lambda when the module is constructed, at the registry's setup.
     */
    val names: Map<Int, KindName> get() = emptyMap()

    /**
     * The JSON codecs of this module's non-event messages (NIP-47's requests, …), which
     * `OptimizedJsonMapper.toJson` and `fromJsonTo` use for a type `core` doesn't know. The registry
     * reads it once, the first time a codec is asked for; build it on first use (a holder `object`,
     * as for [names]), so constructing the module doesn't load the serializers.
     */
    val jsonCodecs: List<JsonCodec<*>> get() = emptyList()

    companion object {
        private val EMPTY = IntArray(0)
    }
}
