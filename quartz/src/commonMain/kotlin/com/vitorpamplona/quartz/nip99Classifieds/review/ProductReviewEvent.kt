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
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.addressesOfKind
import com.vitorpamplona.quartz.nip99Classifieds.review.tags.ReviewRatingTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.Volatile

/**
 * An Open Markets review (kind 31555) of a product or of a merchant. The `d` names the subject,
 * `a:30402:<merchant>:<product-d>` or `p:<merchant>`, so a reviewer holds one review per subject and
 * a newer one replaces the older; an `a` or `p` repeats it for relay filters. A
 * `["rating", <0..1>, "thumb"]` is required; more `rating` tags score named criteria. The content is
 * the review text. An opinion, never proof that its author bought anything.
 *
 * Shopstr also publishes this kind in its own shape (`d=<reviewer>:<product>`, 0-5 scores, no
 * thumb); those have no [subject] and no [score] here.
 */
@Immutable
class ProductReviewEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    AddressHintProvider,
    PubKeyHintProvider,
    SearchableEvent {
    override fun indexableContent() = content

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        visitor.visit(content)
    }

    override fun addressHints(): List<AddressHint> = tags.fastMapNotNull(ATag::parseAsHint)

    // linked*() run on every relay copy; the parse of `d` they share is done once.
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var subjectCache: ReviewSubject? = null

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var subjectParsed = false

    /** `SUBJECT`: the product reviewed (`d`, repeated in `a`). */
    override fun linkedAddressIds(): List<String> = listOfNotNull(product()?.toValue())

    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(PTag::parseAsHint)

    /** `SUBJECT`: the merchant reviewed (`d`, repeated in `p`), or whose product is. */
    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(merchant())

    /**
     * What is reviewed, read from `d`. Null when `d` names neither a product nor a merchant, and
     * when the `a` or `p` next to it names another one: such a review would be found under one
     * subject and counted for the other.
     */
    fun subject(): ReviewSubject? {
        if (subjectParsed) return subjectCache
        val parsed = ReviewSubject.parse(dTag())?.takeUnless(::isContradicted)
        subjectCache = parsed
        subjectParsed = true
        return parsed
    }

    private fun isContradicted(subject: ReviewSubject): Boolean =
        when (subject) {
            is ReviewSubject.Product -> tags.addressesOfKind(ClassifiedsEvent.KIND).any { it != subject.address }

            // Another `p` may mention somebody in the text; none naming the merchant is a mismatch.
            is ReviewSubject.Merchant -> tags.fastMapNotNull(PTag::parseKey).let { it.isNotEmpty() && subject.pubKey !in it }
        }

    /** The reviewed kind-30402 product; null for a merchant's review or no valid [subject]. */
    fun product(): Address? = (subject() as? ReviewSubject.Product)?.address

    /** The merchant reviewed, or whose product is. */
    fun merchant(): HexKey? =
        when (val subject = subject()) {
            is ReviewSubject.Product -> subject.address.pubKeyHex
            is ReviewSubject.Merchant -> subject.pubKey
            null -> null
        }

    fun isMerchantReview(): Boolean = subject() is ReviewSubject.Merchant

    fun ratings(): List<ReviewRatingTag> = tags.ratings()

    /** The required primary score, 0 (negative) to 1 (positive). */
    fun thumb(): Double? = tags.thumb()

    /**
     * The spec's total: thumb × 0.5 + 0.5 × the mean of the category scores. With no categories
     * it is the thumb alone (Shopstr scores a thumb-only review as thumb × 0.5, which the spec's
     * formula does not say). Null without a thumb, which a valid review always carries, and when a
     * category is scored twice.
     */
    fun score(): Double? = scoreOf(ratings())

    /** Everything about the review that breaks the spec; empty when it is well formed. */
    fun problems(): List<OpenMarketsProblem> {
        val collector = ProblemCollector(tags)
        val target = ReviewSubject.parse(dTag())
        collector.exactlyOne(DTag.TAG_NAME) { target != null }
        if (target != null && subject() == null) collector.add(OpenMarketsProblem.SubjectMismatch)
        collector.each(ReviewRatingTag.TAG_NAME) { ReviewRatingTag.parse(it) != null }
        val ratings = ratings()
        if (ratings.none { it.isThumb() }) collector.add(OpenMarketsProblem.Missing(ReviewRatingTag.TAG_NAME))
        if (ratings.hasRepeatedCategory()) collector.add(OpenMarketsProblem.Repeated(ReviewRatingTag.TAG_NAME))
        return collector.problems()
    }

    companion object {
        const val KIND = 31555

        const val PRODUCT_PREFIX = "a:"

        const val MERCHANT_PREFIX = "p:"

        fun dTagFor(product: Address) = ReviewSubject.Product(product).toDTag()

        fun dTagForMerchant(merchant: HexKey) = ReviewSubject.Merchant(merchant).toDTag()

        /** The score of one review's [ratings], as [score] has it. */
        fun scoreOf(ratings: List<ReviewRatingTag>): Double? {
            if (ratings.hasRepeatedCategory()) return null
            val thumb = ratings.firstOrNull { it.isThumb() }?.score ?: return null
            val categories = ratings.filterNot { it.isThumb() }
            if (categories.isEmpty()) return thumb
            return thumb * 0.5 + 0.5 * categories.sumOf { it.score } / categories.size
        }

        private fun List<ReviewRatingTag>.hasRepeatedCategory() = distinctBy { it.category }.size != size

        /** A review of [product]. [categories] are scores from 0 to 1 by name, without the thumb. */
        fun build(
            product: Address,
            thumb: Double,
            review: String = "",
            categories: Map<String, Double> = emptyMap(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ProductReviewEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, review, createdAt) {
            dTag(dTagFor(product))
            product(product)
            scores(thumb, categories)
            initializer()
        }

        /** A review of [merchant] as a seller, whatever they sell. */
        fun buildForMerchant(
            merchant: PTag,
            thumb: Double,
            review: String = "",
            categories: Map<String, Double> = emptyMap(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ProductReviewEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, review, createdAt) {
            dTag(dTagForMerchant(merchant.pubKey))
            merchant(merchant)
            scores(thumb, categories)
            initializer()
        }

        private fun TagArrayBuilder<ProductReviewEvent>.scores(
            thumb: Double,
            categories: Map<String, Double>,
        ) {
            require(ReviewRatingTag.THUMB !in categories) { "The thumb is not a category" }
            require(thumb in 0.0..1.0 && categories.values.all { it in 0.0..1.0 }) { "A score goes from 0 to 1" }
            thumb(thumb)
            ratings(categories)
        }
    }
}
