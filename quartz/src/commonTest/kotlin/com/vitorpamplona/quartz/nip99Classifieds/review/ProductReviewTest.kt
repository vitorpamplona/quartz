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

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Malformed
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Missing
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.Repeated
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem.SubjectMismatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reviews of a product and of a merchant, and the ones that say two things at once. */
class ProductReviewTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    private val other = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val product = Address(30402, merchant, "coffee:250g")

    private fun review(vararg tags: Array<String>) = ProductReviewEvent("11".repeat(32), other, 1L, arrayOf(*tags), "", "00".repeat(64))

    private val thumb = arrayOf("rating", "1", "thumb")

    @Test
    fun aProductReviewNamesItTwice() {
        val event = review(*ProductReviewEvent.build(product, 1.0, "Good", mapOf("quality" to 0.8, "delivery" to 0.4)).tags)
        assertEquals("a:${product.toValue()}", event.dTag())
        assertEquals(listOf(product.toValue()), event.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals(ReviewSubject.Product(product), event.subject())
        assertEquals(product, event.product())
        assertEquals(merchant, event.merchant())
        assertEquals(listOf(product.toValue()), event.linkedAddressIds())
        assertEquals(listOf(merchant), event.linkedPubKeys())
        assertEquals(0.8, event.score()!!, 1e-9)
        assertEquals(emptyList(), event.problems())
    }

    @Test
    fun aMerchantReviewNamesThemTwice() {
        val event = review(*ProductReviewEvent.buildForMerchant(PTag(merchant), 0.0).tags)
        assertEquals("p:$merchant", event.dTag())
        assertTrue(event.isMerchantReview())
        assertNull(event.product())
        assertEquals(merchant, event.merchant())
        assertEquals(emptyList(), event.linkedAddressIds())
        assertEquals(listOf(merchant), event.linkedPubKeys())
        assertEquals(0.0, event.score())
        assertEquals(emptyList(), event.problems())
    }

    @Test
    fun aMismatchHasNoSubject() {
        val wrongProduct = review(arrayOf("d", "a:${product.toValue()}"), arrayOf("a", "30402:$merchant:tea"), thumb)
        assertNull(wrongProduct.subject())
        assertEquals(emptyList(), wrongProduct.linkedAddressIds())
        assertEquals(listOf(SubjectMismatch), wrongProduct.problems())
        val wrongMerchant = review(arrayOf("d", "p:$merchant"), arrayOf("p", other), thumb)
        assertNull(wrongMerchant.merchant())
        assertEquals(listOf(SubjectMismatch), wrongMerchant.problems())
        // Older reviews carry only the `d`.
        assertEquals(product, review(arrayOf("d", "a:${product.toValue()}"), thumb).product())
    }

    @Test
    fun otherAppsIdentifiersNameNothing() {
        for (d in listOf("30402:$merchant:coffee", "g:abc", "$other:coffee", "p:nope", "a:30402:nope:x", "a:30405:$merchant:x", "a:", "p:", "")) {
            assertNull(review(arrayOf("d", d), thumb).subject(), d)
        }
    }

    @Test
    fun scoresOnlyWhatIsWellFormed() {
        val d = arrayOf("d", "p:$merchant")
        assertEquals(listOf(Missing("rating")), review(d).problems())
        assertNull(review(d, arrayOf("rating", "1", "quality")).score())
        val twice = review(d, thumb, arrayOf("rating", "1", "quality"), arrayOf("rating", "0", "quality"))
        assertNull(twice.score())
        assertEquals(listOf(Repeated("rating")), twice.problems())
        for (bad in listOf("NaN", "Infinity", "-0.1", "1.1", "", "five")) {
            val event = review(d, thumb, arrayOf("rating", bad, "quality"))
            assertEquals(1.0, event.score(), bad)
            assertEquals(listOf(Malformed("rating", bad)), event.problems(), bad)
        }
        assertFailsWith<IllegalArgumentException> { ProductReviewEvent.build(product, Double.NaN) }
        assertFailsWith<IllegalArgumentException> { ProductReviewEvent.build(product, 1.0, categories = mapOf("quality" to 5.0)) }
        assertFailsWith<IllegalArgumentException> { ProductReviewEvent.build(product, 1.0, categories = mapOf("thumb" to 1.0)) }
    }

    @Test
    fun aListingWithNoNameIsNoSubject() {
        val nameless = review(arrayOf("d", "a:30402:$merchant:"), thumb)
        assertNull(nameless.subject())
        assertEquals(listOf(Malformed("d", "a:30402:$merchant:")), nameless.problems())
    }

    @Test
    fun writersRefuseWhatReadersDo() {
        for (wrong in listOf(product.copy(kind = 30405), product.copy(pubKeyHex = merchant.uppercase()), product.copy(dTag = ""))) {
            assertFailsWith<IllegalArgumentException>(wrong.toValue()) { ProductReviewEvent.build(wrong, 1.0) }
        }
        for (wrong in listOf(merchant.uppercase(), merchant.dropLast(2), "")) {
            assertFailsWith<IllegalArgumentException>(wrong) { ProductReviewEvent.buildForMerchant(PTag(wrong), 1.0) }
        }
    }
}
