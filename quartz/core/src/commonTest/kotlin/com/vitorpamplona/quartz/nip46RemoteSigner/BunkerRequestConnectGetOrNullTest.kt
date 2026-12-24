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
package com.vitorpamplona.quartz.nip46RemoteSigner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.collections.getOrNull as stdlibGetOrNull

/**
 * The deprecated `nip46RemoteSigner.getOrNull` (what a bare `getOrNull` names in this package)
 * and the standard library's read the same element at every index, in range or not, on every
 * target. Kotlin/JS doesn't check an array's bounds, so `params[k]` reads `undefined` there;
 * both functions check the index themselves.
 */
class BunkerRequestConnectGetOrNullTest {
    private val params = arrayOf("a", "b", "c")

    @Test
    fun theStandardLibrarysReturnsNullOutOfRange() {
        assertEquals("a", params.stdlibGetOrNull(0))
        assertEquals("c", params.stdlibGetOrNull(2))
        assertNull(params.stdlibGetOrNull(3))
        assertNull(params.stdlibGetOrNull(-1))
        assertNull(params.stdlibGetOrNull(Int.MAX_VALUE))
        assertNull(params.stdlibGetOrNull(Int.MIN_VALUE))
        assertNull(emptyArray<String>().stdlibGetOrNull(0))
    }

    @Test
    fun theDeprecatedCopyReadsTheSame() {
        for (k in listOf(Int.MIN_VALUE, -1, 0, 1, 2, 3, 4, Int.MAX_VALUE)) {
            @Suppress("DEPRECATION") // the copy 3.0.0 removes
            val copy = params.getOrNull(k)
            assertEquals(params.stdlibGetOrNull(k), copy, "index $k")
        }
    }
}
