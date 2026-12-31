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
package com.vitorpamplona.quartz.nip99Classifieds.review

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.isPubKey

/** What a kind-31555 review is about, as its `d` spells it. */
@Immutable
sealed interface ReviewSubject {
    /** The `d` of every review of this subject; relays filter on it. */
    fun toDTag(): String

    /** `a:30402:<merchant>:<d>`: one exact listing. */
    data class Product(
        val address: Address,
    ) : ReviewSubject {
        override fun toDTag() = ProductReviewEvent.PRODUCT_PREFIX + address.toValue()
    }

    /** `p:<merchant>`: the seller, whatever they sell. */
    data class Merchant(
        val pubKey: HexKey,
    ) : ReviewSubject {
        override fun toDTag() = ProductReviewEvent.MERCHANT_PREFIX + pubKey
    }

    companion object {
        /** Null for a `d` that names neither, or whose key is not 64 lower-case hex digits, such as another app's reviews on the same kind. */
        fun parse(dTag: String): ReviewSubject? {
            if (dTag.startsWith(ProductReviewEvent.PRODUCT_PREFIX)) {
                val id = dTag.substring(ProductReviewEvent.PRODUCT_PREFIX.length)
                if (!AddressSerializer.isAddressShape(id)) return null
                return Address.parse(id)?.takeIf { it.kind == ClassifiedsEvent.KIND && isPubKey(it.pubKeyHex) }?.let(::Product)
            }
            if (dTag.startsWith(ProductReviewEvent.MERCHANT_PREFIX)) {
                val key = dTag.substring(ProductReviewEvent.MERCHANT_PREFIX.length)
                return if (isPubKey(key)) Merchant(key) else null
            }
            return null
        }
    }
}
