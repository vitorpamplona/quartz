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
import java.util.ServiceConfigurationError
import java.util.ServiceLoader

/**
 * Every Quartz module lists its [KindModule] in `META-INF/services`. R8 rewrites
 * `ServiceLoader.load(X::class.java, X::class.java.classLoader).iterator()` into direct
 * construction of the listed classes, as it does for kotlinx.coroutines' `Dispatchers.Main`, but
 * only in that shape: the loader's one use must be `iterator()`. Passing it on as an `Iterable`
 * (`.toList()`) keeps the reflective lookup in a shrunk app.
 */
internal actual fun discoverKindModules(): List<KindModule> {
    val found = ArrayList<KindModule>()
    try {
        val modules = ServiceLoader.load(KindModule::class.java, KindModule::class.java.classLoader).iterator()
        while (modules.hasNext()) found.add(modules.next())
    } catch (e: ServiceConfigurationError) {
        Log.e("KindRegistry", "A KindModule listed in META-INF/services could not be loaded", e)
    }
    return found
}
