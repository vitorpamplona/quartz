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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The layout every [KindModule] in [AllKinds] keeps, so an app can find the one it needs from the
 * package it reads: one module per protocol package, in that package, named for it, and building
 * only that package's classes.
 */
class KindModuleLayoutTest {
    private val root = "com.vitorpamplona.quartz."

    /** `com.vitorpamplona.quartz.buzz.stream` → `BuzzStreamKindModule`. */
    private fun expectedName(pkg: String) = pkg.removePrefix(root).split('.').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) } + "KindModule"

    @Test
    fun eachModuleIsNamedForItsPackage() {
        AllKinds.modules.forEach { module ->
            val cls = module.javaClass
            assertEquals(expectedName(cls.packageName), cls.simpleName, "${cls.name} is not named for its package")
        }
    }

    @Test
    fun eachModuleBuildsOnlyItsPackagesClasses() {
        AllKinds.modules.forEach { module ->
            val pkg = module.javaClass.packageName
            val stray =
                (module.kinds.map { module.create("0", "0", 0L, it, emptyArray(), "", "") } + module.kinds.map { module.probe(it) })
                    .filterNotNull()
                    .map { it.javaClass.name }
                    .filter { !it.startsWith("$pkg.") }
            assertTrue(stray.isEmpty(), "${module.javaClass.simpleName} builds classes of other packages: $stray")
        }
    }

    /** What each module's [KindModule.kinds] lists is what its [KindModule.create] builds, and nothing else. */
    @Test
    fun eachModuleBuildsExactlyTheKindsItLists() {
        AllKinds.modules.forEach { module ->
            val listed = module.kinds.toSet()
            for (kind in 0..65535) {
                val built = module.create("0", "0", 0L, kind, emptyArray(), "", "")
                if (kind in listed) {
                    assertTrue(built != null, "${module.javaClass.simpleName} lists $kind but builds nothing")
                } else {
                    assertTrue(built == null, "${module.javaClass.simpleName} builds $kind without listing it")
                }
            }
        }
    }

    /** Two modules in one package would split the unit an app installs. */
    @Test
    fun noTwoModulesShareAPackage() {
        val byPackage = AllKinds.modules.groupBy { it.javaClass.packageName }.filterValues { it.size > 1 }
        assertTrue(byPackage.isEmpty(), "packages with two modules: ${byPackage.keys}")
    }
}
