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
package com.vitorpamplona.quartz.nip89AppHandlers

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** From a merchant's recommendation for kind 30402 to the page of one of their listings. */
class MerchantShopLinkTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    private val app = "31990:$merchant:shop"
    private val listing = Address(30402, merchant, "coffee")
    private val naddr = NAddress.create(30402, merchant, "coffee", emptyList())

    private fun handler(vararg tags: Array<String>) = AppDefinitionEvent("11".repeat(32), merchant, 1L, arrayOf(arrayOf("d", "shop"), arrayOf("k", "30402"), *tags), "", "00".repeat(64))

    @Test
    fun readsWhatTheMerchantRecommendsForListings() {
        val event =
            AppRecommendationEvent(
                "11".repeat(32),
                merchant,
                1L,
                arrayOf(arrayOf("d", "30402"), arrayOf("a", app, "wss://relay.example.com", "web"), arrayOf("a", "31990:$merchant:droid", "", "android"), arrayOf("a", "30402:$merchant:x", "", "web")),
                "",
                "00".repeat(64),
            )
        assertEquals(30402, event.supportedKind())
        assertEquals(listOf(app), event.recommendedApps(PlatformType.WEB).map { it.address.toValue() })
        assertEquals(event.address(), AppRecommendationEvent.createAddress(merchant, 30402))
    }

    @Test
    fun opensAListingInTheShop() {
        val shop = handler(arrayOf("web", "https://shop.example/any/<bech32>"), arrayOf("web", "https://shop.example/p/<bech32>", "naddr"), arrayOf("android", "shop:<bech32>"))
        assertEquals("https://shop.example/p/$naddr", shop.linkTo(listing))
        assertEquals("shop:$naddr", shop.linkTo(listing, PlatformType.ANDROID))
        assertNull(shop.linkTo(listing, PlatformType.IOS))
        assertEquals("https://shop.example/any/$naddr", handler(arrayOf("web", "https://shop.example/any/<bech32>")).linkTo(listing))
    }

    @Test
    fun refusesLinksThatAreNotOne() {
        assertNull(handler(arrayOf("web", "https://shop.example/p/<bech32>", "nevent")).linkTo(listing), "made for another entity")
        assertNull(handler(arrayOf("web", "https://shop.example/")).linkTo(listing), "nowhere to put it")
        assertNull(handler(arrayOf("web", "javascript:alert('<bech32>')")).linkTo(listing))
        assertNull(handler(arrayOf("web", "https://shop.example/<bech32>")).linkTo("naddr1/../../x"))
        assertNull(handler().linkTo(listing))
    }

    @Test
    fun refusesSchemesThatInstallCallOrReachIntoTheDevice() {
        val schemes =
            listOf("itms-services", "itms-apps", "tel", "TEL", "sms", "smsto", "mms", "mmsto", "facetime", "facetime-audio", "mailto", "resource") +
                listOf("chrome-extension", "moz-extension", "ms-settings", "search-ms", "smb", "ssh", "ftp")
        for (scheme in schemes) {
            for (platform in PlatformType.entries) {
                assertNull(handler(arrayOf(platform.code, "$scheme:<bech32>")).linkTo(listing, platform), "$scheme on $platform")
                assertNull(handler(arrayOf(platform.code, "$scheme://x/<bech32>")).linkTo(listing, platform), "$scheme on $platform")
            }
        }
        assertEquals("nostr:$naddr", handler(arrayOf("ios", "nostr:<bech32>")).linkTo(listing, PlatformType.IOS))
    }

    @Test
    fun theAppNarrowsTheSchemesAndNeverWidensThem() {
        val shop = handler(arrayOf("ios", "Shop:<bech32>"), arrayOf("ios", "https://shop.example/<bech32>"), arrayOf("android", "tel:<bech32>"))
        assertEquals("Shop:$naddr", shop.linkTo(listing, PlatformType.IOS))
        assertEquals("https://shop.example/$naddr", shop.linkTo(listing, PlatformType.IOS) { it == "https" })
        assertEquals("Shop:$naddr", shop.linkTo(naddr, PlatformType.IOS) { it == "shop" })
        assertNull(shop.linkTo(listing, PlatformType.IOS) { false })
        assertNull(shop.linkTo(listing, PlatformType.ANDROID) { true })
    }
}
