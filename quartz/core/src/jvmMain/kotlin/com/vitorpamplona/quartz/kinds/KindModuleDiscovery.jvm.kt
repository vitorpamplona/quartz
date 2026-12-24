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

import com.vitorpamplona.quartz.utils.Log

/**
 * Quartz's own [KindModule]s, by class name, for the modules that may or may not be on the
 * classpath. Each is also listed in its module's `META-INF/services`, which Android reads
 * (`KindModuleDiscoveryTest` keeps the two in step).
 */
internal val QUARTZ_KIND_MODULES =
    arrayOf(
        "com.vitorpamplona.quartz.kinds.BuzzKindModule",
        "com.vitorpamplona.quartz.kinds.CashuKindModule",
        "com.vitorpamplona.quartz.kinds.CommunityKindModule",
        "com.vitorpamplona.quartz.kinds.ConcordKindModule",
        "com.vitorpamplona.quartz.kinds.ContextVmKindModule",
        "com.vitorpamplona.quartz.kinds.ExperimentalKindModule",
        "com.vitorpamplona.quartz.kinds.MarmotKindModule",
        "com.vitorpamplona.quartz.kinds.NipsKindModule",
        "com.vitorpamplona.quartz.kinds.OpenAgentsKindModule",
        "com.vitorpamplona.quartz.kinds.SignerKindModule",
    )

/**
 * On the JVM, Quartz's modules are looked up by class name rather than through `ServiceLoader`:
 * `ServiceLoader` asks the class loader for every `META-INF/services` file of that name, which
 * opens every jar on the classpath, and that was most of the registry's one-time setup in an app
 * with a long classpath. A class lookup stops at the jar that holds the class. A module that isn't
 * there costs one miss, which still searches every jar, so an app with only `quartz-core` pays
 * what `ServiceLoader` cost and an app with the modules pays less.
 *
 * Android keeps `ServiceLoader`, which R8 turns into direct construction. An app's own module,
 * on either, calls [KindRegistry.install].
 */
internal actual fun discoverKindModules(): List<KindModule> {
    val loader = KindModule::class.java.classLoader
    val found = ArrayList<KindModule>(QUARTZ_KIND_MODULES.size)
    for (name in QUARTZ_KIND_MODULES) {
        val type =
            try {
                Class.forName(name, false, loader)
            } catch (_: ClassNotFoundException) {
                continue
            }
        try {
            found.add(type.getDeclaredConstructor().newInstance() as KindModule)
        } catch (e: ReflectiveOperationException) {
            Log.e("KindRegistry", "The KindModule $name could not be constructed", e)
        } catch (e: LinkageError) {
            Log.e("KindRegistry", "The KindModule $name could not be loaded", e)
        }
    }
    return found
}
