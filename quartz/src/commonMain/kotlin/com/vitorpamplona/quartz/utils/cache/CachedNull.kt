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
package com.vitorpamplona.quartz.utils.cache

/**
 * What an event's derived-data cache field holds once the value was computed and came out
 * null, so a null answer is kept like any other instead of computed again on every read.
 *
 * Events cache what they derive from their own fields in a `@Volatile` field, read once and
 * filled on a miss, not in a `lazy`: a delegate is two objects allocated when the event is
 * built, for every relay copy, read or not (`GcPressureBenchmark.derivedDataCaches`), and a
 * field costs nothing until it is read. An event never changes, so a race computes the value
 * twice and publishes equal ones; `@Volatile` makes the one a reader sees fully built.
 *
 * A body that fails to parse is kept the same way, as this marker: caching the exception (a
 * `Result.failure`) would pin it and its stack trace to the event for as long as it is cached.
 * An accessor that throws on a malformed body parses again to throw a fresh exception.
 *
 * ```
 * @kotlin.jvm.Transient
 * @Volatile
 * private var fooCache: Any? = null // Foo, or CachedNull
 *
 * fun foo(): Foo? {
 *     val cached = fooCache
 *     if (cached != null) return cached as? Foo
 *     val computed = computeFoo()
 *     fooCache = computed ?: CachedNull
 *     return computed
 * }
 * ```
 */
internal object CachedNull
