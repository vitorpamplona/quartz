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
package com.vitorpamplona.quartz.nip15Marketplace

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip15Marketplace.auction.AuctionEvent
import com.vitorpamplona.quartz.nip15Marketplace.bid.BidEvent
import com.vitorpamplona.quartz.nip15Marketplace.bidConfirmation.BidConfirmationEvent
import com.vitorpamplona.quartz.nip15Marketplace.marketplace.MarketplaceEvent
import com.vitorpamplona.quartz.nip15Marketplace.product.ProductEvent
import com.vitorpamplona.quartz.nip15Marketplace.stall.StallEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip15Marketplace` for `KindRegistry`:
 * `AuctionEvent` (30020), `BidEvent` (1021), `BidConfirmationEvent` (1022), `MarketplaceEvent`
 * (30019), `ProductEvent` (30018), `StallEvent` (30017).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip15MarketplaceKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AuctionEvent.KIND, BidEvent.KIND, BidConfirmationEvent.KIND, MarketplaceEvent.KIND, ProductEvent.KIND, StallEvent.KIND)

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
            AuctionEvent.KIND -> {
                AuctionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BidEvent.KIND -> {
                BidEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BidConfirmationEvent.KIND -> {
                BidConfirmationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MarketplaceEvent.KIND -> {
                MarketplaceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductEvent.KIND -> {
                ProductEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StallEvent.KIND -> {
                StallEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // NIP-15 kinds 30017/30018/30019/30020 -- the marketplace family
                // keeps its name and description inside a JSON `content` blob, so
                // the fallback dropped a stall/product/auction NAME into the body
                // tier, where a title can never reach the title band. Decoding
                // failures still reach the funnel, as they do for the buzz kinds.
                is StallEvent -> {
                    event.stallData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                // ProductEvent.categories() is `t` under another name, so the
                // funnel already carries it in the hashtag role -- passing it
                // again would index the same words twice.
                is ProductEvent -> {
                    event.productData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                is MarketplaceEvent -> {
                    event.marketplaceData()?.let { tiers(event, it.name, it.about, null) } ?: tiers(event, null, null, null)
                }

                is AuctionEvent -> {
                    event.auctionData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                BidEvent.KIND to KindName("Marketplace Bid", "15"),
                BidConfirmationEvent.KIND to KindName("Bid Confirmation", "15"),
                StallEvent.KIND to KindName("Marketplace Stall", "15"),
                ProductEvent.KIND to KindName("Marketplace Product", "15"),
                MarketplaceEvent.KIND to KindName("Marketplace", "15"),
                AuctionEvent.KIND to KindName("Marketplace Auction", "15"),
            )
}
