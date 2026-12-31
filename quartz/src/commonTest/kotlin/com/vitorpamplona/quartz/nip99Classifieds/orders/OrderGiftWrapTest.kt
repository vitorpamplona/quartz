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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verifyId
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every order message, built, sealed, wrapped, and opened by both sides as what it was. */
class OrderGiftWrapTest {
    private val buyer = NostrSignerInternal(KeyPair())
    private val merchant = NostrSignerInternal(KeyPair())
    private val orderId = newOrderId()
    private val item = OrderItemTag(Address(30402, merchant.pubKey, "coffee"), 2)
    private val home = OrderAddress(name = "Ada Lovelace", line1 = "12 Market St", city = "Miami", country = "US")

    private val creation =
        OrderCreationEvent.build(
            merchant = PTag(merchant.pubKey),
            items = listOf(item),
            amountInSats = 185_000,
            orderId = orderId,
            shippingOption = Address(30406, merchant.pubKey, "us"),
            address = home,
            email = "ada@example.com",
            phone = "+1 305 555 0100",
            notes = "Ring twice",
        )

    /** Sends [template], checks both copies, and returns what the other side reads. */
    private suspend fun <T : OrderMessageEvent> deliver(
        template: EventTemplate<T>,
        from: NostrSigner,
        to: NostrSigner,
    ): Event {
        val result = NIP17Factory().createOrderNIP17(template, from)
        assertEquals("", result.msg.sig)
        assertTrue(result.msg.verifyId())
        assertEquals(setOf(from.pubKey, to.pubKey), result.wraps.map { it.recipientPubKey() }.toSet())

        val opened =
            listOf(from, to).map { reader ->
                val wrap = result.wraps.single { it.recipientPubKey() == reader.pubKey }
                val seal = assertIs<SealEvent>(wrap.unwrapThrowing(reader))
                assertEquals(0, seal.tags.size, "a seal says nothing")
                assertNull(wrap.expiration())
                assertEquals(1, wrap.tags.size, "the wrap only names its recipient")
                assertIs<OrderMessageEvent>(seal.unsealThrowing(reader))
            }
        for (copy in opened) {
            assertEquals(result.msg.id, copy.id)
            assertEquals(from.pubKey, copy.pubKey)
            assertEquals(template.createdAt, copy.createdAt)
            assertEquals(emptyList(), copy.problems())
            assertEquals(OrderKey(buyer.pubKey, merchant.pubKey, orderId), copy.orderKeyIn { it.buyer == buyer.pubKey })
            assertEquals(template.content, copy.content)
        }
        return opened.last()
    }

    @Test
    fun anOrderReachesTheMerchantWhole() =
        runTest {
            val order = assertIs<OrderCreationEvent>(deliver(creation, buyer, merchant))
            assertEquals(listOf(item), order.items())
            assertEquals(home, order.address())
            assertEquals("Ada Lovelace, 12 Market St, Miami, US", order.freeFormAddress())
            assertEquals("ada@example.com", order.email())
            assertEquals("+1 305 555 0100", order.phone())
        }

    @Test
    fun everyOtherMessageKeepsItsClass() =
        runTest {
            val shop = PTag(merchant.pubKey)
            val shopper = PTag(buyer.pubKey)
            assertIs<PaymentRequestEvent>(
                deliver(PaymentRequestEvent.build(shopper, orderId, 185_000, listOf(PaymentOptionTag(PaymentMedium.BITCOIN, "bc1q"))), merchant, buyer),
            )
            assertIs<OrderStatusEvent>(deliver(OrderStatusEvent.build(shopper, orderId, OrderStatus.PROCESSING), merchant, buyer))
            assertIs<OrderStatusEvent>(deliver(OrderStatusEvent.build(shop, orderId, OrderStatus.CANCELLED), buyer, merchant))
            assertIs<ShippingUpdateEvent>(deliver(ShippingUpdateEvent.build(shopper, orderId, ShippingStatus.SHIPPED, "T1", "Post", 5L), merchant, buyer))
            assertIs<PaymentReceiptEvent>(
                deliver(PaymentReceiptEvent.build(shop, orderId, 185_000, listOf(PaymentProofTag(PaymentMedium.BITCOIN, "bc1q", "ab"))), buyer, merchant),
            )
        }

    @Test
    fun aRequestThatEndsSoonStillArrives() =
        runTest {
            val now = TimeUtils.now()
            val template = PaymentRequestEvent.build(PTag(buyer.pubKey), orderId, 21, listOf(PaymentOptionTag("bitcoin", "bc1q")), expiresAt = now + 60, createdAt = now)
            // deliver() checks that neither the wrap nor the seal took the request's expiry.
            val request = assertIs<PaymentRequestEvent>(deliver(template, merchant, buyer))
            assertEquals(now + 60, request.requestExpiration())
            assertTrue(NIP17Factory().createSeals(RumorAssembler.assembleRumor(merchant, template), setOf(buyer.pubKey), merchant).expirationDelta == null)
        }

    @Test
    fun anExpirationOnTheSealDoesNotRepeatTheRequests() =
        runTest {
            val template = PaymentRequestEvent.build(PTag(buyer.pubKey), orderId, 21, listOf(PaymentOptionTag("bitcoin", "bc1q")), expiresAt = 5_000_000_000L)
            val rumor = RumorAssembler.assembleRumor(merchant, template)
            val seal = SealEvent.create(Rumor.create(rumor), buyer.pubKey, merchant, expirationDelta = 100)
            val request = assertIs<PaymentRequestEvent>(seal.unsealThrowing(buyer))
            assertEquals(emptyList(), request.problems())
            assertEquals(rumor.id, request.id)
        }

    @Test
    fun theClientTagIsInsideTheRumor() =
        runTest {
            val named = NostrSignerWithClientTag(buyer, "Test App")
            val result = NIP17Factory().createOrderNIP17(creation, named)
            assertEquals("Test App", (result.msg as OrderMessageEvent).client()?.name)
        }

    @Test
    fun whatIsNotAnOrderIsNotSent() =
        runTest {
            val noOrder = EventTemplate<OrderCreationEvent>(1, 16, arrayOf(arrayOf("p", merchant.pubKey), arrayOf("type", "1")), "")
            assertFailsWith<IllegalArgumentException> { NIP17Factory().createOrderNIP17(noOrder, buyer) }
            val twoShops = EventTemplate<OrderCreationEvent>(1, 16, creation.tags + arrayOf(arrayOf("p", buyer.pubKey)), "")
            assertFailsWith<IllegalArgumentException> { NIP17Factory().createOrderNIP17(twoShops, buyer) }
            val someoneElses = RumorAssembler.assembleRumor(merchant, creation)
            assertFailsWith<IllegalArgumentException> { NIP17Factory().wrapOrderNIP17(someoneElses, buyer) }
        }

    @Test
    fun aSignedOrderIsARepost() =
        runTest {
            val signed: Event = buyer.sign(creation.createdAt, creation.kind, creation.tags, creation.content)
            assertIs<GenericRepostEvent>(signed)
            assertFalse(signed.sig.isEmpty())
        }

    @Test
    fun anOrderSurvivesADraft() =
        runTest {
            val rumor: Event = RumorAssembler.assembleRumor(buyer, creation)
            val draft = DraftWrapEvent.create("d", rumor, buyer)
            assertIs<OrderCreationEvent>(draft.decryptInnerEvent(buyer))
        }

    @Test
    fun theBuildersRefuseWhatTheSpecDoes() {
        val shop = PTag(merchant.pubKey)
        assertFailsWith<IllegalArgumentException> { OrderCreationEvent.build(shop, emptyList(), 1) }
        assertFailsWith<IllegalArgumentException> { OrderCreationEvent.build(PTag(buyer.pubKey), listOf(item), 1) }
        assertFailsWith<IllegalArgumentException> { OrderCreationEvent.build(shop, listOf(item), -1) }
        assertFailsWith<IllegalArgumentException> { OrderCreationEvent.build(shop, listOf(OrderItemTag(item.address, 0)), 1) }
        assertFailsWith<IllegalArgumentException> { OrderCreationEvent.build(shop, listOf(item), 1, orderId = " ") }
        assertFailsWith<IllegalArgumentException> { PaymentReceiptEvent.build(shop, orderId, 1, emptyList()) }
    }
}
