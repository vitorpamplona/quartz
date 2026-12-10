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
package com.vitorpamplona.quartz.openfumes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsdAmountTest {
    @Test
    fun readsUpToThreeDecimals() {
        assertEquals(2899L, UsdAmount.parseMills("2.899"))
        assertEquals(2890L, UsdAmount.parseMills("2.89"))
        assertEquals(2900L, UsdAmount.parseMills("2.9"))
        assertEquals(3000L, UsdAmount.parseMills("3"))
        assertEquals(480L, UsdAmount.parseMills("0.480"))
        assertEquals(480L, UsdAmount.parseMills(".48"))
        assertEquals(0L, UsdAmount.parseMills("0"))
    }

    @Test
    fun refusesAnythingElse() {
        for (bad in listOf("", ".", "3.", "2.8999", "-2.899", "+1", "1e3", "2,899", " 2.899", "2.899 ", "1.2.3", "abc", "9".repeat(19))) {
            assertNull(UsdAmount.parseMills(bad), bad)
        }
    }

    @Test
    fun writesThreeDecimals() {
        assertEquals("2.899", UsdAmount.format(2899))
        assertEquals("0.480", UsdAmount.format(480))
        assertEquals("1.000", UsdAmount.format(1000))
        assertEquals("0.005", UsdAmount.format(5))
    }

    @Test
    fun stationIds() {
        assertEquals("https://www.openstreetmap.org/node/123456789", OsmStationId.osmUrl("osm:node/123456789"))
        assertEquals("https://www.openstreetmap.org/way/42", OsmStationId.osmUrl("osm:way/42"))
        assertEquals("https://www.openstreetmap.org/relation/7", OsmStationId.osmUrl("osm:relation/7"))
        for (bad in listOf("osm:area/1", "osm:node/", "osm:node/12a", "node/1", "afdc:123456", "osm:/1")) {
            assertNull(OsmStationId.osmUrl(bad), bad)
        }
    }

    @Test
    fun freshness() {
        val now = 2_000_000_000L
        val hour = 3600L
        assertEquals(PriceFreshness.FRESH, PriceFreshness.ofFuel(now - 23 * hour, now))
        assertEquals(PriceFreshness.AGING, PriceFreshness.ofFuel(now - 24 * hour, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofFuel(now - 72 * hour, now))
        assertEquals(PriceFreshness.EXPIRED, PriceFreshness.ofFuel(now - 15 * 24 * hour, now))
        assertEquals(PriceFreshness.FRESH, PriceFreshness.ofCharging(now - 6 * 24 * hour, now))
        assertEquals(PriceFreshness.AGING, PriceFreshness.ofCharging(now - 8 * 24 * hour, now))
        assertEquals(PriceFreshness.STALE, PriceFreshness.ofCharging(now - 31 * 24 * hour, now))
        assertEquals(PriceFreshness.EXPIRED, PriceFreshness.ofCharging(now - 91 * 24 * hour, now))
    }
}
