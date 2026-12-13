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
package com.vitorpamplona.quartz

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Reads a test resource from the classpath (the module's own test resources), else from the
 * folders `TEST_RESOURCES_ROOT` lists, which the `quartz.kmp-module` convention exports onto every
 * test task: the module's `src/commonTest/resources`, then `quartz/testing/resources`.
 */
actual class TestResourceLoader {
    actual fun loadDecompressString(file: String): String = GZIPInputStream(open(file)).bufferedReader().use { it.readText() }

    actual fun loadString(file: String): String = open(file).bufferedReader().use { it.readText() }

    private fun open(file: String): InputStream = openStream(file) ?: throw IllegalArgumentException("Resource not found: $file")

    /** The resource's bytes, as [loadString] finds it, or null: for a test that streams a big file. */
    fun openStream(file: String): InputStream? =
        javaClass.classLoader?.getResourceAsStream(file)
            ?: System
                .getenv("TEST_RESOURCES_ROOT")
                ?.split(File.pathSeparatorChar)
                ?.map { File(it, file) }
                ?.firstOrNull { it.isFile }
                ?.inputStream()
}
