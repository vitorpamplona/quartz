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

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer

/** `["shipping", <30406:pubkey:d>]`: the shipping option the buyer picked. */
class ShippingTag {
    companion object {
        const val TAG_NAME = "shipping"

        private const val SHIPPING_OPTION_KIND = 30406

        fun isTag(tag: Array<String>) = parse(tag) != null

        fun parse(tag: Array<String>): Address? {
            val value = tag.valueOf(TAG_NAME) ?: return null
            return if (AddressSerializer.isAddressShape(value)) Address.parse(value)?.takeIf { it.kind == SHIPPING_OPTION_KIND } else null
        }

        fun parseAddressId(tag: Array<String>): String? = parse(tag)?.toValue()

        fun assemble(option: Address): Array<String> {
            require(option.kind == SHIPPING_OPTION_KIND) { "Not a shipping option: ${option.toValue()}" }
            return arrayOf(TAG_NAME, option.toValue())
        }
    }
}
