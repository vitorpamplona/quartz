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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.onlyOne
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.FreeFormAddressTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAmountTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatusTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingTag
import com.vitorpamplona.quartz.utils.Hex

// The spec refuses a repeated singleton instead of picking one of its values, so the readers of
// identity, money and state answer null when their tag appears twice.

/** 64 lower-case hex digits: the only form two keys can be compared in. */
internal fun isPubKey(value: String): Boolean = Hex.isHexKey(value) && value.none { it in 'A'..'F' }

internal fun TagArray.orderRecipient(): HexKey? = onlyOne(PTag.TAG_NAME, PTag::parseKey)?.takeIf(::isPubKey)

internal fun TagArray.orderId(): String? = onlyOne(OrderTag.TAG_NAME, OrderTag::parse)

internal fun TagArray.orderAmount(): Long? = onlyOne(OrderAmountTag.TAG_NAME, OrderAmountTag::parse)

internal fun TagArray.orderShipping(): Address? = onlyOne(ShippingTag.TAG_NAME, ShippingTag::parse)

internal fun TagArray.statusCode(): String? = onlyOne(OrderStatusTag.TAG_NAME, OrderStatusTag::parse)

/** The message's `type`; null when it is absent or when two `type` tags disagree. */
internal fun TagArray.messageType(): String? {
    var type: String? = null
    fastForEach { tag ->
        val found = MessageTypeTag.parse(tag) ?: return@fastForEach
        if (type != null && type != found) return null
        type = found
    }
    return type
}

internal fun TagArray.orderItems(): List<OrderItemTag> = mapNotNull(OrderItemTag::parse)

internal fun TagArray.freeFormAddress(): String? = firstNotNullOfOrNull(FreeFormAddressTag::parse)

internal fun TagArray.paymentOptions(): List<PaymentOptionTag> = mapNotNull(PaymentOptionTag::parse)

internal fun TagArray.paymentProofs(): List<PaymentProofTag> = mapNotNull(PaymentProofTag::parse)
