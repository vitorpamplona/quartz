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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNullTo
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.EmailTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAmountTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PhoneTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A buyer's order (kind 16, `type` 1) to one merchant: the items, the total they propose in sats,
 * the shipping option and where to send it. A proposal, not a purchase: the merchant recalculates
 * the total and answers with a [PaymentRequestEvent]. `content` holds the buyer's notes.
 *
 * Refuse one whose [orderKey], [OrderKey.swapped], is an order already known: see [orderKeys].
 *
 * Not searchable: see [OrderMessageEvent].
 */
@Immutable
class OrderCreationEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : OrderMessageEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    AddressHintProvider {
    override fun usualAuthor() = OrderRole.BUYER

    /** Only a buyer creates an order, so the roles are never in doubt. */
    override fun orderKeys(): List<OrderKey> = listOfNotNull(orderKey())

    fun buyer(): HexKey = pubKey

    fun merchant(): HexKey? = recipient()

    /** The well-formed items, in tag order; [problems] reports the rest. */
    fun items(): List<OrderItemTag> = tags.orderItems()

    /** The listings ordered (`item`), in tag order. */
    fun itemAddressIds(): List<String> = tags.fastMapNotNull(OrderItemTag::parseAddressId)

    /** The total the buyer proposes, in sats. Never an authoritative price. */
    fun amountInSats(): Long? = tags.orderAmount()

    /** The kind-30406 shipping option the buyer picked. */
    fun shippingOption(): Address? = tags.orderShipping()

    /** [shippingOption] as an address id. */
    fun shippingOptionId(): String? = shippingOption()?.toValue()

    /** The free-form delivery address (`address`). */
    fun freeFormAddress(): String? = tags.freeFormAddress()

    /** The delivery address in parts (`address_*`); null when the order has none of them. */
    fun address(): OrderAddress? = OrderAddress.parse(tags)

    fun email(): String? = tags.firstNotNullOfOrNull(EmailTag::parse)

    fun phone(): String? = tags.firstNotNullOfOrNull(PhoneTag::parse)

    // `item` and `shipping` have no slot for a relay.
    override fun addressHints(): List<AddressHint> = emptyList()

    /** `ITEM`: the listings ordered (`item`), and the shipping option picked (`shipping`). */
    override fun linkedAddressIds(): List<String> {
        var out: ArrayList<String>? = null
        out = tags.fastMapNotNullTo(out, OrderItemTag::parseAddressId)
        out = tags.fastMapNotNullTo(out, ShippingTag::parseAddressId)
        return out ?: emptyList()
    }

    override fun collectProblems(collector: ProblemCollector) {
        collector.exactlyOne(MessageTypeTag.TAG_NAME) { MessageTypeTag.parse(it) == TYPE }
        collector.exactlyOne(OrderAmountTag.TAG_NAME) { OrderAmountTag.parse(it) != null }
        collector.atLeastOne(OrderItemTag.TAG_NAME) { OrderItemTag.parse(it) != null }
        collector.atMostOne(ShippingTag.TAG_NAME) { ShippingTag.parse(it) != null }
        val merchant = merchant() ?: return
        items().forEach {
            if (it.address.pubKeyHex != merchant) collector.add(OpenMarketsProblem.ItemFromAnotherMerchant(it.address))
        }
    }

    companion object {
        /** The `type` of an order creation. */
        const val TYPE = "1"

        /**
         * The unsigned order for [items] of [merchant], proposing [amountInSats] in total. Every
         * item must be the merchant's own. [address] is written in parts and, for clients that read
         * only the older tag, as one line in `address` ([freeFormAddress]).
         */
        fun build(
            merchant: PTag,
            items: List<OrderItemTag>,
            amountInSats: Long,
            orderId: String = newOrderId(),
            shippingOption: Address? = null,
            address: OrderAddress? = null,
            freeFormAddress: String? = address?.toOneLine(),
            email: String? = null,
            phone: String? = null,
            notes: String = "",
            subject: String = "Order $orderId",
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<OrderCreationEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, notes, createdAt) {
            require(items.isNotEmpty()) { "An order needs an item" }
            require(items.all { it.address.pubKeyHex == merchant.pubKey }) { "An order's items must all be sold by its merchant" }

            envelope(merchant, subject, orderId)
            messageType(TYPE)
            amount(amountInSats)
            items(items)
            shippingOption?.let { shippingOption(it) }
            freeFormAddress?.let { freeFormAddress(it) }
            address?.let { address(it) }
            email?.let { email(it) }
            phone?.let { phone(it) }
            initializer()
        }
    }
}
