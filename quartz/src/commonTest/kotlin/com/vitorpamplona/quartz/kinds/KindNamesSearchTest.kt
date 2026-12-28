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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KindNamesSearchTest {
    private fun exact(query: String) = assertIs<KindResolution.Exact>(KindNames.resolve(query), query).kind

    private fun ambiguous(query: String) = assertIs<KindResolution.Ambiguous>(KindNames.resolve(query), query).candidates.map { it.first }

    @Test
    fun aKindIsFoundByItsLabelAndByItsNipName() {
        assertEquals(1, exact("Notes"))
        assertEquals(1, exact("short text note"))
        assertEquals(1, exact("text note"))
        assertEquals(30023, exact("long-form content"))
        assertEquals(1222, exact("voice message"))
        assertEquals(1059, exact("giftwrap"))
        assertEquals(10012, exact("fav relays"))
        assertEquals("Short Text Note", KindNames.specNameFor(1))
        assertNull(KindNames.specNameFor(30168))
    }

    @Test
    fun aSharedOrVagueNameIsNotGuessed() {
        // Both 78 and 30078 are "Application-specific Data" in the NIPs.
        assertEquals(listOf(78, 30078), ambiguous("application-specific data").take(2))
        assertTrue(ambiguous("relay").size > 5)
        assertIs<KindResolution.None>(KindNames.resolve("xqzwv"))
        assertIs<KindResolution.None>(KindNames.resolve("  "))
        assertIs<KindResolution.None>(KindNames.resolve("::"))
    }

    @Test
    fun searchPutsTheBestMatchFirstAndKeepsEverySubstringMatch() {
        val zaps = KindNames.search("zap").map { it.first }
        assertEquals(9735, zaps.first())
        val substring = KindNames.names.filter { it.value.name.contains("zap", ignoreCase = true) }.keys
        assertTrue(zaps.containsAll(substring), "missing ${substring - zaps.toSet()}")
        assertEquals(zaps, KindNames.search("ZAP").map { it.first })
    }

    @Test
    fun everySpecNameBelongsToANamedKind() {
        assertEquals(emptyList(), KIND_SPEC_NAMES.keys.filter { it !in KindNames.names })
    }

    @Test
    fun kindsTheNipsNameAreKnown() {
        for (kind in listOf(1234, 1971, 1987, 2022, 30403, 34128, 3303, 3306, 3309, 3310, 3312, 3313, 20013, 20014, 23311, 23313)) {
            assertTrue(KindNames.infoFor(kind) != null, "$kind")
        }
    }
}
