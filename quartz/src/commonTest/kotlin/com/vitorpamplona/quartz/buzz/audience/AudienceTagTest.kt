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
package com.vitorpamplona.quartz.buzz.audience

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.test.Test
import kotlin.test.assertEquals

class AudienceTagTest {
    private fun ev(vararg tags: Array<String>) = Event("00".repeat(32), "cc".repeat(32), 1, 9, arrayOf(*tags), "hi", "ff".repeat(64))

    @Test
    fun theRelaysShapes() {
        // buzz-core attention.rs: false only for an ["audience","agents"] tag; any such tag anywhere
        // wins; case-sensitive.
        assertEquals(true, ev().earnsAttention())
        assertEquals(false, ev(arrayOf("audience", "agents")).earnsAttention())
        assertEquals(false, ev(arrayOf("audience", "details"), arrayOf("audience", "agents")).earnsAttention())
        assertEquals(false, ev(arrayOf("p", "aa".repeat(32)), arrayOf("audience", "agents", "extra")).earnsAttention())
        assertEquals(true, ev(arrayOf("audience", "details")).earnsAttention())
        assertEquals(true, ev(arrayOf("Audience", "agents")).earnsAttention())
        assertEquals(true, ev(arrayOf("audience", "Agents")).earnsAttention())
        assertEquals(true, ev(arrayOf("audience")).earnsAttention())
        assertEquals(true, ev(arrayOf("audience", "")).earnsAttention())
    }
}
