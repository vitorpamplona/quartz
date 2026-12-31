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
package com.vitorpamplona.quartz.nip99Classifieds.shipping

import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Malformed
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Missing
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ConduitShippingTableTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.UnitPriceBasis
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.UnitPriceTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What a shipping option charges and takes, in the spec's form, Gamma's and Conduit's. */
class ShippingRatesTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"

    private fun option(vararg tags: Array<String>) = ShippingOptionEvent("11".repeat(32), merchant, 1L, arrayOf(*tags), "", "00".repeat(64))

    private val basic =
        arrayOf(
            arrayOf("d", "us"),
            arrayOf("title", "US"),
            arrayOf("price", "5", "USD"),
            arrayOf("country", "US"),
            arrayOf("service", "standard"),
        )

    @Test
    fun readsLimitsAndUnitPrices() {
        val event =
            option(
                *basic,
                arrayOf("weight-min", "0.1", "kg"),
                arrayOf("weight-max", "30", "kg"),
                arrayOf("dim-min", "1x1x1", "cm"),
                arrayOf("dim-max", "100x50x50", "cm"),
                arrayOf("price-weight", "1.5", "EUR", "kg"),
                arrayOf("price-volume", "2", "cm3"),
                arrayOf("price-distance", "0.1", "", "km"),
            )
        assertEquals(emptyList(), event.problems())
        assertEquals(100.0, event.minWeight()?.inGrams())
        assertEquals(30_000.0, event.maxWeight()?.inGrams())
        assertEquals("1x1x1", event.minSize()?.dimensions)
        assertEquals(listOf(100.0, 50.0, 50.0), event.maxSize()?.sidesInCentimeters())
        assertEquals(
            listOf(
                UnitPriceTag(UnitPriceBasis.WEIGHT, "1.5", "EUR", "kg"),
                UnitPriceTag(UnitPriceBasis.VOLUME, "2", "USD", "cm3"),
                UnitPriceTag(UnitPriceBasis.DISTANCE, "0.1", "USD", "km"),
            ),
            event.unitPrices(),
        )
    }

    @Test
    fun garbageIsLeftOut() {
        val event =
            option(
                *basic,
                arrayOf("price-weight"),
                arrayOf("price-weight", "1"),
                arrayOf("price-weight", "1", "USD"),
                arrayOf("price-weight", "-1", "USD", "kg"),
                arrayOf("price-weight", "", "", ""),
                arrayOf("price-volume", "NaN", "cm"),
                arrayOf("weight-max", "lots", "kg"),
            )
        assertEquals(emptyList(), event.unitPrices())
        assertNull(event.maxWeight())
        assertNull(option(arrayOf("price-weight", "1", "kg")).unitPrices().single().currency)
    }

    @Test
    fun reportsWhatIsMissing() {
        assertEquals(listOf(Missing("price"), Missing("country")), option(*basic.filterNot { it[0] == "price" || it[0] == "country" }.toTypedArray()).problems())
        assertEquals(listOf(Malformed("service", "teleport")), option(*basic.filterNot { it[0] == "service" }.toTypedArray(), arrayOf("service", "teleport")).problems())
    }

    private val table =
        """{"title":"US rates","originCountry":"US","currency":"USD","version":2,
            "domestic":{"freeShippingThresholdMinor":10000,"rules":[{"country":"US","bands":[
                {"maxWeightGrams":2000,"priceMinor":900},{"maxWeightGrams":500,"priceMinor":500},{"maxWeightGrams":"x","priceMinor":1},7]}]},
            "international":{"freeShippingThresholdMinor":0,"rules":[{"country":"ca","bands":[{"maxWeightGrams":500,"priceMinor":2500}]},{"bands":[]}]}}"""

    @Test
    fun readsConduitsRates() {
        val rates = assertNotNull(option(arrayOf("conduit_shipping_table", "2", table)).conduitShippingTable())
        assertEquals(listOf("US", "CA"), rates.countries())
        assertEquals("USD", rates.currency)
        assertEquals(2L, rates.version)
        assertEquals(500L, rates.priceMinor("us", 500))
        assertEquals(900L, rates.priceMinor("US", 501))
        assertNull(rates.priceMinor("US", 2001), "too heavy is not free")
        assertNull(rates.priceMinor("PT", 1))
        assertEquals(0L, rates.priceMinor("US", 500, subtotalMinor = 10_000))
        assertEquals(500L, rates.priceMinor("US", 500, subtotalMinor = 9_999))
        assertEquals(2500L, rates.priceMinor("CA", 1, subtotalMinor = 5), "a threshold of 0 is none")
    }

    @Test
    fun aBrokenConduitTableIsNone() {
        for (bad in listOf("", "null", "[]", "{", "{}", "7", """{"currency":"USD"}""", """{"currency":"USD","domestic":[]}""", """{"currency":5,"domestic":{"rules":[]}}""", "[".repeat(50_000), "x".repeat(200_000))) {
            assertNull(ConduitShippingTableTag.parse(arrayOf("conduit_shipping_table", "2", bad)), bad.take(40))
        }
        assertNull(ConduitShippingTableTag.parse(arrayOf("conduit_shipping_table", "2")))
    }
}
