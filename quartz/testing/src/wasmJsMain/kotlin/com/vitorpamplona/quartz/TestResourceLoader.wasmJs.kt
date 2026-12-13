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

import com.vitorpamplona.quartz.utils.GZip
import kotlin.js.ExperimentalWasmJsInterop

@OptIn(ExperimentalWasmJsInterop::class)
private fun testResourcesRoot(): String? = js("process.env.TEST_RESOURCES_ROOT")

// Kotlin/Wasm emits an ES module, which has no `require`: getBuiltinModule loads fs there.
@OptIn(ExperimentalWasmJsInterop::class)
private fun fileExists(path: String): Boolean = js("process.getBuiltinModule('fs').existsSync(path)")

// latin1 maps each byte to one char, 0 to 255.
@OptIn(ExperimentalWasmJsInterop::class)
private fun readLatin1(path: String): String = js("process.getBuiltinModule('fs').readFileSync(path, 'latin1')")

/**
 * Reads under the folders `TEST_RESOURCES_ROOT` lists (`:`-separated), which the `quartz.kmp-module`
 * convention exports onto the Node test tasks: the module's `src/commonTest/resources`, then
 * `quartz/testing/resources`.
 */
actual class TestResourceLoader actual constructor() {
    actual fun loadDecompressString(file: String): String = GZip.decompress(readBytes(file))

    actual fun loadString(file: String): String = readBytes(file).decodeToString()

    private fun readBytes(file: String): ByteArray {
        val roots = testResourcesRoot() ?: throw IllegalStateException("TEST_RESOURCES_ROOT is not set")
        val path =
            roots.split(':').map { "$it/$file" }.firstOrNull { fileExists(it) }
                ?: throw IllegalArgumentException("Resource not found: $file in $roots")
        val text = readLatin1(path)
        return ByteArray(text.length) { text[it].code.toByte() }
    }
}
