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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

import kotlin.test.Test
import kotlin.test.assertEquals

class TagNameValueHasherTest {
    /** The store's tag index holds these hashes: the shortcut must give the stored values. */
    @Test
    fun hashTagMatchesHashForEveryName() {
        for (seed in listOf(0L, 1L, -7L, 123456789L)) {
            val hasher = TagNameValueHasher(seed)
            for (name in listOf("p", "e", "a", "t", "d", "P", "E", "k", "")) {
                for (value in listOf("", "x", "a".repeat(64), "30023:${"b".repeat(64)}:slug", "caf\u00e9")) {
                    assertEquals(hasher.hash(name, value), hasher.hashTag(name, value), "seed=$seed name=$name value=$value")
                }
            }
        }
    }
}
