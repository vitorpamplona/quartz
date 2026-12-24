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
 * The event kinds one protocol package knows how to build, installed into [KindRegistry]. Quartz
 * has one per package with kinds, named for the package: `nip68Picture`'s is
 * `com.vitorpamplona.quartz.nip68Picture.Nip68PictureKindModule`, `buzz/stream`'s
 * `com.vitorpamplona.quartz.buzz.stream.BuzzStreamKindModule`. [AllKinds] lists them all, and the
 * registry installs that list unless the app opts out ([KindAutoInstall]). An app adds its own
 * kinds with a module of its own, or one kind at a time with [KindRegistry.install] and an
 * `EventBuilder`.
 *
 * A kind has one owner, whose [create] builds its class. A kind other apps reuse (30078, 38000,
 * 30100 and others) can also be [claims]ed: a claimant's [claim] builds its class when the tags
 * are its shape and answers null otherwise. Claims are tried in [claimOrder] before the owner.
 *
 * [create] and [claim] are `when`s over the module's kinds rather than one object per kind, so
 * installing a module allocates nothing per kind, and nothing outside a module names its classes:
 * an app that never installs a module ships none of its code once R8 has run. It is an abstract
 * class rather than an interface so its defaults aren't copied into every module's class file:
 * the registry loads all of them when it installs [AllKinds], and their bytes are what that costs.
 */
abstract class KindModule {
    /** The kinds whose class this module owns. [create] answers each of them with a non-null event. */
    abstract val kinds: IntArray

    /** Kinds another module owns where [claim] builds this module's class for some tags. */
    open val claims: IntArray get() = EMPTY

    /** Among the modules claiming [kind], lower goes first; ties go by install order. */
    open fun claimOrder(kind: Int): Int = 0

    /** The event for one of [kinds], or null for any other kind. */
    abstract fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event?

    /** This module's class for a kind in [claims] when [tags] and [content] are its shape, else null. */
    open fun claim(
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
    open fun probe(kind: Int): Event? = null

    /**
     * The fields [event] splits into for NIP-50 search when it is one of this module's searchable
     * classes, else null. Each branch splits exactly what the class's `indexableContent()` joins;
     * a searchable class with no branch here falls back to that whole text in the body tier. See
     * [SearchFieldExtractor], which asks [KindRegistry.indexableFields].
     */
    open fun indexableFields(event: Event): IndexableFields? = null

    /** The kinds whose subjects [subjects] reads. */
    open val subjectKinds: IntArray get() = EMPTY

    /**
     * The records [event] nominates as what it is about ([SubjectReferences]) when its kind is in
     * [subjectKinds], else null. Reads the kind and tags only, never the runtime class, so a plain
     * [Event] gives the same answer.
     */
    open fun subjects(event: Event): SubjectReferences? = null

    /**
     * English labels and defining NIPs of this module's kinds, for [KindNames]. The registry reads
     * it once per install and keeps the result, so a module may build the map on every read.
     */
    open val names: Map<Int, KindName> get() = emptyMap()

    companion object {
        private val EMPTY = IntArray(0)
    }
}
