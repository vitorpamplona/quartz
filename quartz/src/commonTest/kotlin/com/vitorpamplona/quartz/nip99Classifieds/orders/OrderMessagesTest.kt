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
package com.vitorpamplona.quartz.nip99Classifieds.orders

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ExternalReactionEvent
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.ItemFromAnotherMerchant
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Malformed
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Missing
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Repeated
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The spec's own examples (documentation.openmarkets.pub, orders and payments), and broken ones. */
class OrderMessagesTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    private val buyer = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val stranger = "d83e4ae33c3e901405398d1f8b622b6ab5d0f887d57d444c5304021b2d6a9a4b"
    private val order = "coffee-2026-08-17-01"
    private val coffee = "30402:$merchant:coffee-ethiopia-250g"

    /** A rumor as a gift wrap hands it over: no `sig`. */
    private fun rumor(
        pubKey: String,
        kind: Int,
        vararg tags: Array<String>,
        content: String = "",
        sig: String = "",
    ): Event =
        Event.fromJson(
            Event("11".repeat(32), pubKey, 1_786_924_900L, kind, arrayOf(*tags), content, sig).toJson().let {
                if (sig.isEmpty()) it.replace(",\"sig\":\"\"", "") else it
            },
        )

    private val specOrder =
        arrayOf(
            arrayOf("p", merchant),
            arrayOf("subject", "Order $order"),
            arrayOf("type", "1"),
            arrayOf("order", order),
            arrayOf("amount", "185000"),
            arrayOf("item", coffee, "1"),
            arrayOf("shipping", "30406:$merchant:us-standard"),
            arrayOf("address_name", "Ada Lovelace"),
            arrayOf("address_line1", "12 Market St"),
            arrayOf("address_city", "Miami"),
            arrayOf("address_region", "FL"),
            arrayOf("address_postal", "33101"),
            arrayOf("address_country", "US"),
        )

    private fun change(
        name: String,
        vararg with: Array<String>,
    ) = arrayOf(*specOrder.filterNot { it[0] == name }.toTypedArray(), *with)

    private fun problemsOf(vararg tags: Array<String>): List<OpenMarketsProblem> = (rumor(buyer, 16, *tags) as OrderCreationEvent).problems()

    @Test
    fun readsTheSpecOrder() {
        val event = assertIs<OrderCreationEvent>(rumor(buyer, 16, *specOrder, content = "Please leave the package at reception."))
        assertEquals(emptyList(), event.problems())
        assertEquals(buyer, event.buyer())
        assertEquals(merchant, event.merchant())
        assertEquals(185_000L, event.amountInSats())
        assertEquals(listOf(OrderItemTag(Address(30402, merchant, "coffee-ethiopia-250g"), 1)), event.items())
        assertEquals(Address(30406, merchant, "us-standard"), event.shippingOption())
        assertEquals("Ada Lovelace, 12 Market St, Miami, FL 33101, US", event.address()?.toOneLine())
        assertEquals("FL", event.address()?.region)
        assertNull(event.freeFormAddress())
        assertEquals(OrderKey(buyer, merchant, order), event.orderKey())
        assertEquals(listOf(OrderKey(buyer, merchant, order)), event.orderKeys())
        assertEquals(listOf(coffee, "30406:$merchant:us-standard"), event.linkedAddressIds())
        // A direct message to the merchant, for the chat rooms and relay planners.
        assertIs<BaseDMGroupEvent>(event)
        assertEquals(setOf(buyer, merchant), event.groupMembers())
        assertEquals(setOf(merchant), event.chatroomKey(buyer).users)
        assertTrue(event.isAuthorizedIn(OrderKey(buyer, merchant, order)))
    }

    @Test
    fun readsTheSpecPaymentRequest() {
        val event =
            assertIs<PaymentRequestEvent>(
                rumor(
                    merchant,
                    16,
                    arrayOf("p", buyer),
                    arrayOf("subject", "order-payment"),
                    arrayOf("type", "2"),
                    arrayOf("order", order),
                    arrayOf("amount", "21000"),
                    arrayOf("payment", "lightning", "lnbc210u1..."),
                    arrayOf("payment", "bitcoin", "bc1q..."),
                    arrayOf("payment", "carrier-pigeon", "coop 7"),
                    arrayOf("expiration", "1786954500"),
                ),
            )
        assertEquals(emptyList(), event.problems())
        assertEquals(OrderKey(buyer, merchant, order), event.orderKey())
        assertEquals(1_786_954_500L, event.requestExpiration())
        val (lightning, bitcoin, unknown) = event.paymentOptions()
        assertEquals(PaymentMedium.LIGHTNING, lightning.medium)
        assertEquals("lnbc210u1...", lightning.bolt11())
        assertEquals(PaymentMedium.BITCOIN, bitcoin.medium)
        assertNull(unknown.medium)
        assertEquals("carrier-pigeon", unknown.mediumCode)
        assertTrue(event.isExpired(bitcoin, 1_786_954_500L))
        assertFalse(event.isExpired(bitcoin, 1_786_954_499L))
    }

    @Test
    fun readsTheSpecStatusAndCancellation() {
        val key = OrderKey(buyer, merchant, order)

        fun status(
            from: String,
            to: String,
            code: String,
        ) = assertIs<OrderStatusEvent>(rumor(from, 16, arrayOf("p", to), arrayOf("subject", "order-info"), arrayOf("type", "3"), arrayOf("order", order), arrayOf("status", code)))

        val confirmed = status(merchant, buyer, "confirmed")
        assertEquals(emptyList(), confirmed.problems())
        assertEquals(OrderStatus.CONFIRMED, confirmed.status())
        assertEquals(key, confirmed.orderKey())
        assertTrue(confirmed.isAuthorizedIn(key))

        // From the message alone the buyer's cancellation reads as a merchant's; the known order settles it.
        val cancelled = status(buyer, merchant, "cancelled")
        assertTrue(key in cancelled.orderKeys())
        assertEquals(key, cancelled.orderKeyIn { it == key })
        assertTrue(cancelled.isAuthorizedIn(key))

        assertFalse(status(buyer, merchant, "confirmed").isAuthorizedIn(key), "a buyer cannot confirm")
        assertFalse(status(stranger, buyer, "cancelled").isAuthorizedIn(key), "a stranger with the order id")
        assertFalse(key in status(stranger, buyer, "cancelled").orderKeys())

        val unknown = status(merchant, buyer, "refunded")
        assertNull(unknown.status())
        assertEquals("refunded", unknown.statusCode())
        assertFalse(unknown.isAuthorizedIn(key))
        assertEquals(listOf<OpenMarketsProblem>(Malformed("status", "refunded")), unknown.problems())
    }

    @Test
    fun readsTheSpecShippingUpdate() {
        val event =
            assertIs<ShippingUpdateEvent>(
                rumor(
                    merchant,
                    16,
                    arrayOf("p", buyer),
                    arrayOf("subject", "shipping-info"),
                    arrayOf("type", "4"),
                    arrayOf("order", order),
                    arrayOf("status", "shipped"),
                    arrayOf("tracking", "TRACK123456"),
                    arrayOf("carrier", "Example Post"),
                    arrayOf("eta", "1787356800"),
                ),
            )
        assertEquals(emptyList(), event.problems())
        assertEquals(ShippingStatus.SHIPPED, event.status())
        assertEquals("TRACK123456", event.tracking())
        assertEquals("Example Post", event.carrier())
        assertEquals(1_787_356_800L, event.eta())
        assertFalse(event.isAuthorizedIn(OrderKey(merchant, buyer, order)), "the buyer does not ship")
    }

    @Test
    fun readsTheSpecReceipt() {
        val event =
            assertIs<PaymentReceiptEvent>(
                rumor(
                    buyer,
                    17,
                    arrayOf("p", merchant),
                    arrayOf("subject", "order-receipt"),
                    arrayOf("order", order),
                    arrayOf("amount", "21000"),
                    arrayOf("payment", "ecash", "https://mint.example.com", "cashuAbc"),
                    arrayOf("payment", "fiat", "order-9"),
                ),
            )
        assertEquals(OrderKey(buyer, merchant, order), event.orderKey())
        assertEquals(21_000L, event.amountInSats())
        val (ecash, fiat) = event.paymentProofs()
        assertEquals("cashuAbc", ecash.proof)
        assertFalse("cashuAbc" in ecash.toString(), "bearer money stays out of logs")
        assertNull(fiat.proof)
        assertEquals(listOf<OpenMarketsProblem>(Malformed("payment", "fiat")), event.problems())
        assertEquals(setOf(PaymentProblem.NOT_CHECKABLE), event.proofProblems(ecash, 21_000))
        assertEquals(setOf(PaymentProblem.NO_PROOF), event.proofProblems(fiat, 21_000))
    }

    @Test
    fun aTypeNobodyDefinedIsStillAnOrderMessage() {
        val five = assertIs<UnrecognizedOrderMessageEvent>(rumor(merchant, 16, arrayOf("p", buyer), arrayOf("type", "5"), arrayOf("order", order)))
        assertEquals(listOf("5"), five.types())
        assertFalse(five.isAuthorizedIn(OrderKey(buyer, merchant, order)))
        val two = assertIs<UnrecognizedOrderMessageEvent>(rumor(merchant, 16, arrayOf("type", "3"), arrayOf("type", "1"), arrayOf("order", order)))
        assertNull(two.orderKey())
    }

    @Test
    fun onlyUnsignedRumorsWithTheTagsAreOrders() {
        val sig = "00".repeat(64)
        val receipt = arrayOf(arrayOf("order", order), arrayOf("payment", "fiat", "a", "b"))
        assertIs<GenericRepostEvent>(rumor(buyer, 16, *specOrder, sig = sig))
        assertIs<GenericRepostEvent>(rumor(buyer, 16, arrayOf("type", "1")))
        assertIs<GenericRepostEvent>(rumor(buyer, 16, arrayOf("order", order)))
        assertIs<GenericRepostEvent>(rumor(buyer, 16, arrayOf("type"), arrayOf("order", "")))
        assertIs<ExternalReactionEvent>(rumor(buyer, 17, *receipt, sig = sig))
        assertIs<ExternalReactionEvent>(rumor(buyer, 17, arrayOf("order", order)))
        assertIs<ExternalReactionEvent>(rumor(buyer, 17, arrayOf("k", "web"), arrayOf("i", "https://example.com")))
        assertIs<GenericRepostEvent>(EventFactory.probe(16))
        assertIs<ExternalReactionEvent>(EventFactory.probe(17))
    }

    @Test
    fun reportsEveryWayAnOrderBreaksTheSpec() {
        assertEquals(listOf<OpenMarketsProblem>(Missing("subject")), problemsOf(*change("subject")))
        assertEquals(listOf<OpenMarketsProblem>(Missing("amount")), problemsOf(*change("amount")))
        assertEquals(listOf<OpenMarketsProblem>(Missing("item")), problemsOf(*change("item")))
        assertEquals(listOf<OpenMarketsProblem>(Repeated("amount")), problemsOf(*specOrder, arrayOf("amount", "1")))
        assertEquals(listOf<OpenMarketsProblem>(Repeated("p")), problemsOf(*specOrder, arrayOf("p", stranger)))
        assertEquals(listOf<OpenMarketsProblem>(Repeated("order")), problemsOf(*specOrder, arrayOf("order", "other")))
        assertEquals(listOf<OpenMarketsProblem>(Repeated("type")), problemsOf(*specOrder, arrayOf("type", "1")))
        assertEquals(listOf<OpenMarketsProblem>(Malformed("shipping", "free")), problemsOf(*change("shipping", arrayOf("shipping", "free"))))
        assertEquals(
            listOf<OpenMarketsProblem>(ItemFromAnotherMerchant(Address(30402, stranger, "x"))),
            problemsOf(*specOrder, arrayOf("item", "30402:$stranger:x", "2")),
        )
        for (bad in listOf("-1", "+5", "1.5", "1e3", " 5", "", "1,000", "NaN", "99999999999999999999", "2100000000000001", "\u0661")) {
            assertEquals(listOf<OpenMarketsProblem>(Malformed("amount", bad)), problemsOf(*change("amount", arrayOf("amount", bad))), bad)
        }
        for (bad in listOf("0", "-1", "1.0", "", "two", "99999999999999999999")) {
            assertEquals(listOf<OpenMarketsProblem>(Malformed("item", coffee)), problemsOf(*change("item", arrayOf("item", coffee, bad))), bad)
        }
        for (bad in listOf("30405:$merchant:x", "30402:$merchant:", "30402:nope:x", "coffee")) {
            assertEquals(listOf<OpenMarketsProblem>(Malformed("item", bad)), problemsOf(*change("item", arrayOf("item", bad, "1"))), bad)
        }
        assertEquals(listOf<OpenMarketsProblem>(Malformed("item", coffee)), problemsOf(*change("item", arrayOf("item", coffee))), "no quantity")
    }

    @Test
    fun aRepeatedIdentityNamesNoOrder() {
        assertNull((rumor(buyer, 16, *specOrder, arrayOf("p", stranger)) as OrderMessageEvent).orderKey())
        assertNull((rumor(buyer, 16, *specOrder, arrayOf("order", "b")) as OrderMessageEvent).orderKey())
        assertNull((rumor(buyer, 16, *change("p", arrayOf("p", merchant.uppercase()))) as OrderMessageEvent).orderKey())
        assertNull((rumor(buyer, 16, *change("p", arrayOf("p", "zz".repeat(32)))) as OrderMessageEvent).orderKey())
    }

    @Test
    fun unknownAddressPartsAreKept() {
        val event = rumor(buyer, 16, *specOrder, arrayOf("address_block", "7"), arrayOf("address_", "x"), arrayOf("address_line2", " ")) as OrderCreationEvent
        assertEquals(mapOf("block" to "7"), event.address()?.other)
        assertEquals(OrderAddress.parse(event.tags), event.address())
        assertEquals(OrderAddress.parse(event.tags).hashCode(), event.address().hashCode())
        assertNotEquals(OrderAddress(city = "Miami"), OrderAddress(city = "Miami", other = mapOf("block" to "7")))
        assertNotEquals(OrderAddress(city = "Miami"), OrderAddress(name = "Miami"))
        assertNull(event.address()?.line2)
    }

    @Test
    fun orderKeysReadBackAndIdsAreUnguessable() {
        val key = OrderKey(buyer, merchant, "a:b")
        assertEquals(key, OrderKey.parse(key.toValue()))
        assertNull(OrderKey.parse("$buyer:$merchant"))
        assertNull(OrderKey.parse("$buyer:nope:x"))
        assertEquals(OrderRole.BUYER, key.roleOf(buyer))
        assertEquals(OrderRole.MERCHANT, key.roleOf(merchant))
        assertNull(key.roleOf(stranger))
        assertEquals(merchant, key.counterpartOf(buyer))
        assertEquals(32, newOrderId().length)
        assertNotEquals(newOrderId(), newOrderId())
    }
}
