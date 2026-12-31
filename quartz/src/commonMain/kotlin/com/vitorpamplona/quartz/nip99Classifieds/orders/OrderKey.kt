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
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

/** The side of an order a key is on. */
enum class OrderRole {
    BUYER,
    MERCHANT,
}

/**
 * What names an order: a buyer picks the [orderId], so it is unique only among that buyer's own
 * orders with that [merchant]. Never look an order up by its id alone.
 */
@Immutable
data class OrderKey(
    val buyer: HexKey,
    val merchant: HexKey,
    val orderId: String,
) {
    /** The side [pubKey] is on; the merchant when it is both, null when it is neither. */
    fun roleOf(pubKey: HexKey): OrderRole? =
        when (pubKey) {
            merchant -> OrderRole.MERCHANT
            buyer -> OrderRole.BUYER
            else -> null
        }

    /** The other party of the order, as [pubKey] sees it. */
    fun counterpartOf(pubKey: HexKey): HexKey = if (pubKey == merchant) buyer else merchant

    /** The same id with the two parties in each other's place: another order, if the merchant ever bought from the buyer. */
    fun swapped(): OrderKey = OrderKey(merchant, buyer, orderId)

    /** `<buyer>:<merchant>:<order id>`, the form the spec writes. */
    fun toValue(): String = "$buyer:$merchant:$orderId"

    override fun toString(): String = toValue()

    companion object {
        /** Reads [toValue] back; null when it is not one. The order id may itself contain `:`. */
        fun parse(value: String): OrderKey? {
            val parts = value.split(":", limit = 3)
            if (parts.size != 3 || parts[2].isBlank()) return null
            if (!isPubKey(parts[0]) || !isPubKey(parts[1])) return null
            return OrderKey(parts[0], parts[1], parts[2])
        }
    }
}

private const val ORDER_ID_BYTES = 16

/** A new order id: 128 bits from the secure random source, in hex. */
fun newOrderId(): String = RandomInstance.bytes(ORDER_ID_BYTES).toHexKey()
