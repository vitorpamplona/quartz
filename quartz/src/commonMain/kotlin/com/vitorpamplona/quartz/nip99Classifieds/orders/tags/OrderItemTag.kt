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
package com.vitorpamplona.quartz.nip99Classifieds.orders.tags

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip99Classifieds.toDigitsLongOrNull

/** `["item", <30402:pubkey:d>, <quantity>]`: one listing of an order and how many of it. */
@Stable
data class OrderItemTag(
    val address: Address,
    val quantity: Long = 1,
) {
    fun toTagArray() = assemble(address, quantity)

    companion object {
        const val TAG_NAME = "item"

        // A literal rather than ClassifiedsEvent.KIND, as ShippingOptionTag does.
        private const val LISTING_KIND = 30402

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** Null unless the address is a kind-30402 listing's and the quantity a positive integer. */
        fun parse(tag: Array<String>): OrderItemTag? {
            val address = parseListing(tag) ?: return null
            val quantity = tag.getOrNull(2)?.toDigitsLongOrNull()?.takeIf { it > 0 } ?: return null
            return OrderItemTag(address, quantity)
        }

        fun parseAddressId(tag: Array<String>): String? = parseListing(tag)?.toValue()

        private fun parseListing(tag: Array<String>): Address? {
            val value = tag.valueOf(TAG_NAME) ?: return null
            return if (AddressSerializer.isAddressShape(value)) Address.parse(value)?.takeIf { it.kind == LISTING_KIND && it.dTag.isNotBlank() } else null
        }

        fun assemble(
            address: Address,
            quantity: Long,
        ): Array<String> {
            require(address.kind == LISTING_KIND && address.dTag.isNotBlank()) { "Not a listing: ${address.toValue()}" }
            require(quantity > 0) { "Not a quantity: $quantity" }
            return arrayOf(TAG_NAME, address.toValue(), quantity.toString())
        }
    }
}
