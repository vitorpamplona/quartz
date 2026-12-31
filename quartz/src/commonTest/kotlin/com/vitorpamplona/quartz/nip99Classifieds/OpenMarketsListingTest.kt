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
package com.vitorpamplona.quartz.nip99Classifieds

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Malformed
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Missing
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Repeated
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.SupersedesItself
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.WrongParentCount
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PackageSizeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PricePeriod
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceRecurrence
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductImageTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.WeightTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A listing against the Open Markets rules: what can be sold, and what a careless one gets wrong. */
class OpenMarketsListingTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    private val id = "11".repeat(32)
    private val sig = "00".repeat(64)

    private fun listing(vararg tags: Array<String>) = ClassifiedsEvent(id, merchant, 1L, arrayOf(*tags), "", sig)

    private val minimal = arrayOf(arrayOf("d", "coffee"), arrayOf("title", "Coffee"), arrayOf("price", "18.50", "USD"))

    private fun with(vararg tags: Array<String>) = listing(*minimal, *tags)

    private fun without(
        name: String,
        vararg tags: Array<String>,
    ) = listing(*minimal.filterNot { it[0] == name }.toTypedArray(), *tags)

    @Test
    fun aListingNeedsNoPictureToBeSold() {
        assertEquals(emptyList(), with().problems())
        assertTrue(with().isPurchasable())
        assertFalse(with().isWellFormed(), "the older check wants a picture")
        assertTrue(with(arrayOf("status", "active"), arrayOf("stock", "3")).isPurchasable())
        assertTrue(with(arrayOf("stock", "em_estoque")).isPurchasable(), "an unreadable stock is unknown, not zero")
        assertTrue(with(arrayOf("visibility", "pre-order")).isPurchasable())
        assertTrue(without("price", arrayOf("price", "0", "SATS")).isPurchasable(), "free is a price")
    }

    @Test
    fun whatIsNotForSaleIsNotPurchasable() {
        assertFalse(with(arrayOf("status", "sold")).isPurchasable())
        assertFalse(with(arrayOf("stock", "0")).isPurchasable())
        assertFalse(with(arrayOf("visibility", "hidden")).isPurchasable())
        assertFalse(with(arrayOf("type", "variable", "physical")).isPurchasable())
        assertFalse(without("price").isPurchasable())
        assertFalse(without("title").isPurchasable())
        assertFalse(without("d").isPurchasable())
        for (repeated in listOf(arrayOf("price", "1", "USD"), arrayOf("title", "Tea"), arrayOf("d", "tea"))) {
            assertFalse(with(repeated).isPurchasable(), repeated[0])
            assertEquals(listOf<OpenMarketsProblem>(Repeated(repeated[0])), with(repeated).problems())
        }
        assertFalse(with(arrayOf("stock", "5"), arrayOf("stock", "0")).isPurchasable())
    }

    @Test
    fun aPriceIsANonNegativeDecimal() {
        for (bad in listOf("-1", "+1", "1e3", "1,000", "NaN", "Infinity", "1.", ".5", "0x10", "", " ", "\u0661")) {
            val event = without("price", arrayOf("price", bad, "USD"))
            assertFalse(event.isPurchasable(), bad)
            assertTrue(event.problems().any { it is Malformed && it.tagName == "price" } || event.price() == null, bad)
        }
        assertFalse(without("price", arrayOf("price", "5")).isPurchasable(), "no currency")
        assertEquals(listOf<OpenMarketsProblem>(Missing("price")), without("price").problems())
    }

    @Test
    fun readsTheFrequenciesInTheWild() {
        fun read(frequency: String?) = PriceTag("5", "USD", frequency).recurrence()
        assertEquals(PriceRecurrence(1, PricePeriod.MONTH), read("month"))
        assertEquals(PriceRecurrence(1, PricePeriod.MONTH), read("M"))
        assertEquals(PriceRecurrence(1, PricePeriod.HOUR), read("Hour"))
        assertEquals(PriceRecurrence(1, PricePeriod.MONTH), read("P1M"))
        assertEquals(PriceRecurrence(2, PricePeriod.WEEK), read("P2W"))
        assertEquals(PriceRecurrence(1, PricePeriod.HOUR), read("PT1H"))
        assertEquals(PriceRecurrence(1, PricePeriod.YEAR), read("Y"))
        for (other in listOf(null, "", "one-time", "fixed", "request", "hour, incall", "PT1M", "P1H", "P0D", "P99999D", "P1M2D")) assertNull(read(other), other)
        assertEquals("month", PriceTag.recurring("5", "USD", PricePeriod.MONTH).frequency)
    }

    @Test
    fun imagesFollowTheSellersOrder() {
        val event =
            with(
                arrayOf("image", "https://x/c.jpg", "800x600", "2"),
                arrayOf("image", "https://x/none.jpg"),
                arrayOf("image", "https://x/a.jpg", "", "0"),
                arrayOf("image", "https://x/b.jpg", "junk", "1"),
            )
        assertEquals(listOf("https://x/a.jpg", "https://x/b.jpg", "https://x/c.jpg", "https://x/none.jpg"), event.images())
        assertEquals("https://x/a.jpg", event.image())
        assertEquals(800, event.productImages()[2].dimensions?.width)
        assertEquals(600, event.imageMetas()[2].dimension?.height)
        assertEquals(listOf("https://x/z.jpg", "https://x/y.jpg"), with(arrayOf("image", "https://x/z.jpg"), arrayOf("image", "https://x/y.jpg")).images())
        assertEquals(1, with(arrayOf("image", "https://x/z.jpg", "", "first")).problems().size)
        assertTrue(arrayOf("image", "u", "", "3").contentEquals(ProductImageTag("u", order = 3).toTagArray()))
    }

    @Test
    fun weightAndSizeConvert() {
        val event = with(arrayOf("weight", "2", "lb"), arrayOf("dim", "10x20x5", "in"))
        assertEquals(907.18474, event.weight()!!.inGrams()!!, 1e-9)
        assertEquals(listOf(25.4, 50.8, 12.7), event.packageSize()!!.sidesInCentimeters()!!.map { kotlin.math.round(it * 10) / 10 })
        assertEquals(listOf(40.0, 50.0), with(arrayOf("dim", "40x50", "cm")).packageSize()?.sides())
        assertNull(with(arrayOf("weight", "2", "stone")).weight()?.inGrams())
        for (bad in listOf("heavy", "-1", "NaN", "1e99", "")) assertNull(with(arrayOf("weight", bad, "kg")).weight(), bad)
        for (bad in listOf("10", "1x2x3x4", "axbxc", "x", "-1x2x3", "")) assertNull(with(arrayOf("dim", bad, "cm")).packageSize(), bad)
        assertEquals(listOf<OpenMarketsProblem>(Malformed("weight", "2")), with(arrayOf("weight", "2")).problems())
    }

    @Test
    fun aCollectionIsNotAPlace() {
        val collection = "30405:$merchant:eu"
        val event = with(arrayOf("location", collection), arrayOf("g", collection))
        assertNull(event.location())
        assertNull(event.geohash())
        assertEquals(Address(30405, merchant, "eu"), event.locationCollection())
        assertEquals(Address(30405, merchant, "eu"), event.geohashCollection())
        assertFalse(collection in event.indexableContent())
        assertEquals(emptyList(), event.problems())
        val place = with(arrayOf("location", "Miami, FL"), arrayOf("g", "dhwfx"))
        assertEquals("Miami, FL", place.location())
        assertEquals("dhwfx", place.geohash())
        assertNull(place.locationCollection())
        assertNull(place.geohashCollection())
    }

    @Test
    fun supersedesNamesAnotherListing() {
        val old = with(arrayOf("supersedes", "30402:$merchant:old"))
        assertEquals("30402:$merchant:old", old.supersededAddressId())
        assertEquals(emptyList(), old.problems())
        val self = with(arrayOf("supersedes", "30402:$merchant:coffee"))
        assertNull(self.supersedes())
        assertEquals(listOf<OpenMarketsProblem>(SupersedesItself), self.problems())
        assertNull(with(arrayOf("supersedes", "30405:$merchant:old")).supersedes())
        assertNull(with(arrayOf("supersedes", "30402:$merchant:a"), arrayOf("supersedes", "30402:$merchant:b")).supersedes())
    }

    @Test
    fun aVariationHasOneParent() {
        val type = arrayOf("type", "variation", "physical")
        assertEquals(listOf<OpenMarketsProblem>(WrongParentCount), with(type).problems())
        assertEquals(emptyList(), with(type, arrayOf("a", "30402:$merchant:shirt"), arrayOf("a", "30405:$merchant:all")).problems())
        assertEquals(listOf<OpenMarketsProblem>(WrongParentCount), with(type, arrayOf("a", "30402:$merchant:x"), arrayOf("a", "30402:$merchant:y")).problems())
    }

    @Test
    fun buildersWriteWhatTheAccessorsRead() {
        val collection = Address(30405, merchant, "eu")
        val template =
            ClassifiedsEvent.build("Coffee", PriceTag("5", "USD", null), "Beans", dTag = "coffee") {
                weight(WeightTag("250", "g"))
                packageSize(PackageSizeTag("10x10x5", "cm"))
                productImages(listOf(ProductImageTag("https://x/a.jpg", order = 0)))
                supersedes(Address(30402, merchant, "old"))
                locationOf(collection)
                geohashOf(collection)
                collections(listOf(collection))
            }
        val event = ClassifiedsEvent(id, merchant, 1L, template.tags, template.content, sig)
        assertEquals(emptyList(), event.problems())
        assertEquals(250.0, event.weight()?.inGrams())
        assertEquals("10x10x5", event.packageSize()?.dimensions)
        assertEquals(collection, event.locationCollection())
        assertEquals("old", event.supersedes()?.dTag)
        assertTrue(event.isPurchasable())
    }

    @Test
    fun anInactiveListingIsNotOneForSale() {
        val active = ClassifiedsEvent.build("Coffee", PriceTag("5", "USD", null), "Beans", dTag = "coffee")
        val template = InactiveClassifiedsEvent.build(active)
        val event = EventFactory.create<Event>(id, merchant, 1L, template.kind, template.tags, template.content, sig)
        assertIs<InactiveClassifiedsEvent>(event)
        assertEquals(30403, event.kind)
        assertFalse((event as Event) is SearchableEvent)
        assertEquals("Coffee", event.title())
        assertEquals("Beans", event.listing().content)
        assertEquals(Address(30403, merchant, "coffee"), event.address())
        assertEquals(30402, event.activate(2L).kind)
    }

    @Test
    fun aCollectionIsBuiltWhole() {
        val template =
            ProductCollectionEvent.build(
                title = "Europe",
                products = listOf(Address(30402, merchant, "coffee")),
                dTag = "eu",
                image = "https://x/eu.jpg",
                summary = "From Lisbon",
                shippingOptions = listOf(Address(30406, merchant, "eu-post")),
                location = "Lisbon",
                geohash = "eyckp",
            )
        val event = assertNotNull(ProductCollectionEvent(id, merchant, 1L, template.tags, template.content, sig))
        assertEquals("From Lisbon", event.summary())
        assertEquals("Lisbon", event.location())
        assertEquals(listOf("30406:$merchant:eu-post"), event.shippingOptions().map { it.address.toValue() })
        assertTrue(ProductCollectionEvent.isProductCollection(template.tags))
    }

    @Test
    fun aNegativeStockIsNoneLeft() {
        for (none in listOf("-1", "-0.5", "0.0", " -3 ", "-99999999999999999999")) assertFalse(with(arrayOf("stock", none)).isPurchasable(), none)
        for (unknown in listOf("em_estoque", "", "-", "0.5", "99999999999999999999")) assertTrue(with(arrayOf("stock", unknown)).isPurchasable(), unknown)
        assertNull(with(arrayOf("stock", "-1")).stock())
    }

    @Test
    fun aFormatIsOneOfTheTwo() {
        assertEquals(listOf<OpenMarketsProblem>(Malformed("type", "simple")), with(arrayOf("type", "simple", "foo")).problems())
        for (fine in listOf(arrayOf("type", "simple"), arrayOf("type", "simple", ""), arrayOf("type", "simple", "digital"))) assertEquals(emptyList(), with(fine).problems())
    }

    @Test
    fun aListingInCapitalsIsNoListing() {
        val itself = with(arrayOf("supersedes", "30402:${merchant.uppercase()}:coffee"))
        assertNull(itself.supersedes())
        assertEquals(listOf<OpenMarketsProblem>(Malformed("supersedes", "30402:${merchant.uppercase()}:coffee")), itself.problems())
    }

    @Test
    fun writersRefuseWhatReadersDo() {
        fun write(initializer: TagArrayBuilder<ClassifiedsEvent>.() -> Unit) = ClassifiedsEvent.build("Coffee", PriceTag("5", "USD", null), "", initializer = initializer)
        val listing = Address(30402, merchant, "tea")
        val collection = Address(30405, merchant, "drinks")
        write {
            supersedes(listing)
            locationOf(collection)
            geohashOf(collection)
            collections(listOf(collection))
            parentProduct(listing)
        }
        for (wrong in listOf(collection, listing.copy(pubKeyHex = merchant.uppercase()), listing.copy(dTag = ""))) {
            assertFailsWith<IllegalArgumentException> { write { supersedes(wrong) } }
            assertFailsWith<IllegalArgumentException> { write { parentProduct(wrong) } }
        }
        for (wrong in listOf(listing, collection.copy(pubKeyHex = merchant.uppercase()))) {
            assertFailsWith<IllegalArgumentException> { write { locationOf(wrong) } }
            assertFailsWith<IllegalArgumentException> { write { geohashOf(wrong) } }
            assertFailsWith<IllegalArgumentException> { write { collections(listOf(wrong)) } }
        }
        assertFailsWith<IllegalArgumentException> { OrderItemTag(listing.copy(dTag = " "), 1).toTagArray() }
    }

    @Test
    fun aHugeValueIsAnAnswerNotACrash() {
        val digits = "1".repeat(100_000)
        for (value in listOf(digits, "$digits.$digits", "1.".repeat(50_000), "P$digits", "a:".repeat(50_000), "-$digits")) {
            val event =
                listing(
                    arrayOf("d", value),
                    arrayOf("title", value),
                    arrayOf("price", value, value, value),
                    arrayOf("stock", value),
                    arrayOf("weight", value, value),
                    arrayOf("dim", value, value),
                    arrayOf("type", value, value),
                    arrayOf("supersedes", value),
                    arrayOf("location", value),
                    arrayOf("image", value, value, value),
                )
            event.problems()
            event.isPurchasable()
            event.price()?.recurrence()
        }
    }

    @Test
    fun theCoverAndTheUrlsAreTheGallerys() {
        val orders = listOf(null, "", "0", "1", "1", "2", "-1", "x", "1.5", "${Long.MAX_VALUE}", "99999999999999999999")
        val random = Random(7)
        repeat(2_000) { round ->
            val gallery =
                List(random.nextInt(6)) { place ->
                    val url = if (random.nextInt(6) == 0) "" else "https://x.example/$place"
                    val order = orders[random.nextInt(orders.size)]
                    if (order == null) arrayOf("image", url) else arrayOf("image", url, "", order)
                }
            val event = with(arrayOf("image"), arrayOf("r", "x", "", "0"), *gallery.toTypedArray())
            val expected = event.productImages().map { it.url }
            assertEquals(expected, event.images(), "round $round")
            assertEquals(expected.firstOrNull(), event.image(), "round $round")
        }
        assertEquals("b", with(arrayOf("image", "a"), arrayOf("image", "b", "", "3"), arrayOf("image", "c", "", "3")).image())
    }
}
