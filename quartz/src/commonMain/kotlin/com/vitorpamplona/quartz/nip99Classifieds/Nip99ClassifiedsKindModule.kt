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

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.UnrecognizedKind30405Event
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.UnrecognizedKind30406Event

/**
 * The event kinds of `com.vitorpamplona.quartz.nip99Classifieds` for `KindRegistry`:
 * `ClassifiedsEvent` (30402), `ProductCollectionEvent` (30405), `ShippingOptionEvent` (30406),
 * `ProductReviewEvent` (31555).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip99ClassifiedsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ClassifiedsEvent.KIND, ProductCollectionEvent.KIND, ShippingOptionEvent.KIND, ProductReviewEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            ClassifiedsEvent.KIND -> {
                ClassifiedsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductCollectionEvent.KIND -> {
                if (ProductCollectionEvent.isProductCollection(tags)) {
                    ProductCollectionEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30405Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ShippingOptionEvent.KIND -> {
                if (ShippingOptionEvent.isShippingOption(tags)) {
                    ShippingOptionEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30406Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ProductReviewEvent.KIND -> {
                ProductReviewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            ProductCollectionEvent.KIND -> ProductCollectionEvent("0", "0", 0L, emptyArray(), "", "")
            ShippingOptionEvent.KIND -> ShippingOptionEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // location() and categories() (`t`) close its indexableContent(),
                // and the funnel already carries both roles, so they are not passed.
                is ClassifiedsEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                // Open Markets 30405: the same shape as the products it lists.
                is ProductCollectionEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                // Open Markets 30406: the carrier is how a courier option is looked up, and the
                // pickup `location` already reaches the funnel.
                is ShippingOptionEvent -> {
                    tiers(event, event.title(), event.carrier(), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ClassifiedsEvent.KIND to KindName("Classifieds", "99"),
                ProductCollectionEvent.KIND to KindName("Product Collection", "99"),
                ShippingOptionEvent.KIND to KindName("Shipping Option", "99"),
                ProductReviewEvent.KIND to KindName("Product Review", "99"),
            )
}
