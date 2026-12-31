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
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.EmailTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.EtaTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.FreeFormAddressTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAmountTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatusTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PhoneTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatusTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.TrackingTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.CarrierTag

/** The tags every order message carries: its one recipient, its subject and the order's id. */
internal fun <T : OrderMessageEvent> TagArrayBuilder<T>.envelope(
    recipient: PTag,
    subject: String,
    orderId: String,
) {
    require(isPubKey(recipient.pubKey)) { "Not a public key: ${recipient.pubKey}" }
    require(orderId.isNotBlank()) { "An order needs an id" }
    recipient(recipient)
    subject(subject)
    orderId(orderId)
}

fun <T : OrderMessageEvent> TagArrayBuilder<T>.recipient(recipient: PTag) = addUnique(recipient.toTagArray())

fun <T : OrderMessageEvent> TagArrayBuilder<T>.subject(subject: String) = addUnique(SubjectTag.assemble(subject))

fun <T : OrderMessageEvent> TagArrayBuilder<T>.orderId(orderId: String) = addUnique(OrderTag.assemble(orderId))

fun <T : OrderMessageEvent> TagArrayBuilder<T>.messageType(type: String) = addUnique(MessageTypeTag.assemble(type))

fun <T : OrderMessageEvent> TagArrayBuilder<T>.amount(sats: Long) = addUnique(OrderAmountTag.assemble(sats))

fun TagArrayBuilder<OrderCreationEvent>.items(items: List<OrderItemTag>) = addAll(items.map { it.toTagArray() })

fun TagArrayBuilder<OrderCreationEvent>.shippingOption(option: Address) = addUnique(ShippingTag.assemble(option))

fun TagArrayBuilder<OrderCreationEvent>.freeFormAddress(address: String) = addUnique(FreeFormAddressTag.assemble(address))

fun TagArrayBuilder<OrderCreationEvent>.address(address: OrderAddress) = addAllUnique(address.toTags().toTypedArray())

fun TagArrayBuilder<OrderCreationEvent>.email(email: String) = addUnique(EmailTag.assemble(email))

fun TagArrayBuilder<OrderCreationEvent>.phone(phone: String) = addUnique(PhoneTag.assemble(phone))

fun TagArrayBuilder<PaymentRequestEvent>.paymentOptions(options: List<PaymentOptionTag>) = addAll(options.map { it.toTagArray() })

fun TagArrayBuilder<PaymentRequestEvent>.requestExpiration(expiresAt: Long) = addUnique(ExpirationTag.assemble(expiresAt))

fun TagArrayBuilder<OrderStatusEvent>.status(status: OrderStatus) = addUnique(OrderStatusTag.assemble(status))

fun TagArrayBuilder<ShippingUpdateEvent>.status(status: ShippingStatus) = addUnique(ShippingStatusTag.assemble(status))

fun TagArrayBuilder<ShippingUpdateEvent>.tracking(number: String) = addUnique(TrackingTag.assemble(number))

fun TagArrayBuilder<ShippingUpdateEvent>.carrier(name: String) = addUnique(CarrierTag.assemble(name))

fun TagArrayBuilder<ShippingUpdateEvent>.eta(time: Long) = addUnique(EtaTag.assemble(time))

fun TagArrayBuilder<PaymentReceiptEvent>.paymentProofs(proofs: List<PaymentProofTag>) = addAll(proofs.map { it.toTagArray() })
