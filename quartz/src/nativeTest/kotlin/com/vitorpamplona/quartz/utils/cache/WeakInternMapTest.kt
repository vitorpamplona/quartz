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
@file:OptIn(NativeRuntimeApi::class)

package com.vitorpamplona.quartz.utils.cache

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WeakInternMapTest {
    private class Box(
        val n: Int,
    )

    @Test
    fun theFirstValueWinsAndEqualKeysResolveToIt() {
        val map = WeakInternMap<String, Box>()
        val first = Box(1)
        assertSame(first, map.intern("a", first))
        assertSame(first, map.intern("a", Box(2)))
        assertSame(first, map.get("a"))
        assertEquals(1, map.size())
    }

    @Test
    fun getIsNullForAnUnknownKey() {
        assertNull(WeakInternMap<String, Box>().get("nope"))
    }

    @Test
    fun aValueNobodyHoldsIsCollectedAndGetDropsItsEntry() {
        val map = WeakInternMap<String, Box>()
        internAndDiscard(map, "gone", 1)
        GC.collect()

        assertNull(map.get("gone-0"))
        assertEquals(0, map.size(), "get should drop the dead entry")
    }

    @Test
    fun aCollectedSlotIsReplacedByTheNextIntern() {
        val map = WeakInternMap<String, Box>()
        internAndDiscard(map, "slot", 1)
        GC.collect()

        val fresh = Box(7)
        assertSame(fresh, map.intern("slot-0", fresh))
        assertSame(fresh, map.get("slot-0"))
        assertEquals(1, map.size())
    }

    @Test
    fun keysSeenOnceAreSweptWithoutBeingLookedUpAgain() {
        val map = WeakInternMap<String, Box>()
        // Each round's keys are never asked for again: only the sweep on insert can remove them.
        // Without it the map would hold every one of the 20,000 keys.
        for (round in 0 until 20) {
            internAndDiscard(map, "round$round", 1_000)
            GC.collect()
        }
        assertTrue(map.size() < 4 * WeakInternMap.MIN_SWEEP_SIZE, "dead entries should be swept, still ${map.size()}")
    }

    @Test
    fun liveValuesSurviveSweeps() {
        val map = WeakInternMap<String, Box>()
        val kept = List(500) { Box(it) }
        kept.forEachIndexed { i, box -> map.intern("kept-$i", box) }

        for (round in 0 until 10) {
            internAndDiscard(map, "churn$round", 1_000)
            GC.collect()
        }

        kept.forEachIndexed { i, box ->
            assertSame(box, map.get("kept-$i"))
            assertSame(box, map.intern("kept-$i", Box(-1)))
        }
    }

    @Test
    fun clearEmptiesTheMap() {
        val map = WeakInternMap<String, Box>()
        val held = Box(1)
        map.intern("a", held)
        map.clear()
        assertEquals(0, map.size())
        assertNull(map.get("a"))
    }

    @Test
    fun stripedRemoveWithAnExpectedValueSparesAReplacedEntry() {
        val map = StripedHashMap<String, Box>()
        val old = Box(1)
        val new = Box(2)
        map.put("k", old)
        map.put("k", new)

        assertFalse(map.remove("k", old))
        assertSame(new, map.get("k"))
        assertTrue(map.remove("k", new))
        assertNull(map.get("k"))
        assertEquals(0, map.size())
    }

    /** Interns [count] values no one keeps, in a frame of its own so none stays on the test's stack. */
    private fun internAndDiscard(
        map: WeakInternMap<String, Box>,
        prefix: String,
        count: Int,
    ) {
        for (i in 0 until count) map.intern("$prefix-$i", Box(i))
    }
}
