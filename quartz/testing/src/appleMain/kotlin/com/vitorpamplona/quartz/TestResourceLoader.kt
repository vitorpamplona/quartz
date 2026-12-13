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
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.posix.getenv
import platform.posix.memcpy

/**
 * Reads under the folders `TEST_RESOURCES_ROOT` lists (`:`-separated; the simulator gets it as
 * `SIMCTL_CHILD_TEST_RESOURCES_ROOT`), which the `quartz.kmp-module` convention exports: the
 * module's `src/commonTest/resources`, then `quartz/testing/resources`.
 */
actual class TestResourceLoader {
    actual fun loadDecompressString(file: String): String = GZip.decompress(loadFileData(file))

    @OptIn(ExperimentalForeignApi::class)
    actual fun loadString(file: String): String = NSString.stringWithContentsOfFile(path(file), encoding = NSUTF8StringEncoding, error = null) as String

    @OptIn(ExperimentalForeignApi::class)
    fun loadFileData(file: String): ByteArray = NSData.dataWithContentsOfFile(path(file))?.toByteArray() ?: throw IllegalArgumentException("Resource not found: $file")

    @OptIn(ExperimentalForeignApi::class)
    private fun path(file: String): String {
        val roots = getenv("TEST_RESOURCES_ROOT")?.toKString() ?: throw IllegalStateException("TEST_RESOURCES_ROOT is not set")
        return roots.split(':').map { "$it/$file" }.firstOrNull { NSFileManager.defaultManager.fileExistsAtPath(it) }
            ?: throw IllegalArgumentException("Resource not found: $file in $roots")
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) {
        out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    }
    return out
}
