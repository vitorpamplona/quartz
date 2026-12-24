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

import java.util.ServiceLoader
import kotlin.test.Test
import kotlin.test.assertEquals

class KindModuleServicesTest {
    /**
     * Android finds Quartz's modules through their `META-INF/services` files and the JVM by the
     * class names core lists, so a module both lists and names. With every module on the
     * classpath, the two must find the same set.
     */
    @Test
    fun theJvmInstallsWhatTheServiceFilesList() {
        val listed = ServiceLoader.load(KindModule::class.java, KindModule::class.java.classLoader).map { it.javaClass.name }.toSet()
        val installed = KindRegistry.modules.map { it.javaClass.name }.toSet() - CoreKindModule::class.java.name
        assertEquals(listed, installed)
    }
}
