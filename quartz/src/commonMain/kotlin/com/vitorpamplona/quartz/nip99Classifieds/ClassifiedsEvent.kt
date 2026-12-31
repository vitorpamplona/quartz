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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.kinds.ContentFormat
import com.vitorpamplona.quartz.kinds.FormattedContentEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.containsAllTagNamesWithValues
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNullTo
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.HashtagTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.publishedAt.PublishedAtProvider
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip18Reposts.quotes.QTag
import com.vitorpamplona.quartz.nip19Bech32.addressHintsTo
import com.vitorpamplona.quartz.nip19Bech32.addressIds
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.eventHintsTo
import com.vitorpamplona.quartz.nip19Bech32.eventIds
import com.vitorpamplona.quartz.nip19Bech32.pubKeyHintsTo
import com.vitorpamplona.quartz.nip19Bech32.pubKeys
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip23LongContent.tags.PublishedAtTag
import com.vitorpamplona.quartz.nip23LongContent.tags.SummaryTag
import com.vitorpamplona.quartz.nip23LongContent.tags.TitleTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetupParser
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitPubKeys
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.client
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.CollectionReference
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PackageSizeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductImageTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StockTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SupersedesTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.WeightTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.Volatile
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Immutable
class ClassifiedsEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    PublishedAtProvider,
    PubKeyHintProvider,
    EventHintProvider,
    AddressHintProvider,
    SearchableEvent,
    FormattedContentEvent {
    override fun contentFormat() = ContentFormat.MARKDOWN

    // A listing is searched by where it is and what category it is in as much as by
    // its title: the location and the `t` categories follow the body.
    override fun indexableContent() = (listOfNotNull(title(), summary(), content, location()) + categories()).joinToString("\n")

    // The read path: hands over the same fields indexableContent() joins, without
    // building the joined string a scan would throw away.
    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(title())) return
        if (!visitor.visit(summary())) return
        if (!visitor.visit(content)) return
        if (!visitor.visit(location())) return
        // Walks the tags in place: this runs per event per search keystroke, and
        // categories() would build a list only to discard it.
        for (tag in tags) {
            val category = HashtagTag.parse(tag) ?: continue
            if (!visitor.visit(category)) return
        }
    }

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var citedNIP19Cache: List<Entity>? = null

    /** NIP-19 entities cited as `nostr:` URIs in the markdown description, parsed once. */
    fun citedNIP19(): List<Entity> = citedNIP19Cache ?: findNostrUris(content).also { citedNIP19Cache = it }

    override fun pubKeyHints(): List<PubKeyHint> {
        var out: ArrayList<PubKeyHint>? = null
        out = tags.fastMapNotNullTo(out, PTag::parseAsHint)
        out = tags.fastMapNotNullTo(out, ZapSplitSetupParser::parseAsHint)
        out = citedNIP19().pubKeyHintsTo(out)
        return out ?: emptyList()
    }

    // linked*() run on every relay copy of the event, and each is three tag scans plus
    // concatenations; the event is immutable, so they are built once per instance.
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var linkedPubKeysCache: List<HexKey>? = null

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var linkedEventIdsCache: List<HexKey>? = null

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var linkedAddressIdsCache: List<String>? = null

    override fun linkedPubKeys(): List<HexKey> = linkedPubKeysCache ?: (mentionKeys() + tags.zapSplitPubKeys() + citedNIP19().pubKeys()).also { linkedPubKeysCache = it }

    /** Users mentioned with `p` tags (NIP-27 / NIP-08), in tag order. */
    fun mentions(): List<PTag> = tags.mapNotNull(PTag::parse)

    /** The keys of [mentions] (`p`), in tag order. */
    fun mentionKeys(): List<HexKey> = tags.fastMapNotNull(PTag::parseKey)

    override fun eventHints(): List<EventIdHint> {
        var out: ArrayList<EventIdHint>? = null
        out = tags.fastMapNotNullTo(out, ETag::parseAsHint)
        out = tags.fastMapNotNullTo(out, QTag::parseEventAsHint)
        out = citedNIP19().eventHintsTo(out)
        return out ?: emptyList()
    }

    override fun linkedEventIds(): List<HexKey> = linkedEventIdsCache ?: (tags.mapNotNull(ETag::parseId) + tags.mapNotNull(QTag::parseEventId) + citedNIP19().eventIds()).also { linkedEventIdsCache = it }

    override fun addressHints(): List<AddressHint> {
        var out: ArrayList<AddressHint>? = null
        out = tags.fastMapNotNullTo(out, ATag::parseAsHint)
        out = tags.fastMapNotNullTo(out, QTag::parseAddressAsHint)
        out = citedNIP19().addressHintsTo(out)
        return out ?: emptyList()
    }

    override fun linkedAddressIds(): List<String> =
        linkedAddressIdsCache
            ?: (tags.mapNotNull(ATag::parseAddressId) + tags.mapNotNull(QTag::parseValidAddress) + citedNIP19().addressIds()).also { linkedAddressIdsCache = it }

    fun title() = tags.firstNotNullOfOrNull(TitleTag::parse)

    /** The first of [images]. */
    fun image() = tags.firstImageUrl()

    fun condition() = tags.firstNotNullOfOrNull(ConditionTag::parse)

    fun conditionValid() = tags.firstNotNullOfOrNull(ConditionTag::parseCondition)

    /** The gallery's urls, in the seller's sort order when they gave one, else in tag order. */
    fun images() = tags.imageUrls()

    /** The gallery with the size and sort order each image declares, in the order of [images]. */
    fun productImages(): List<ProductImageTag> = tags.productImages()

    fun status() = tags.firstNotNullOfOrNull(StatusTag::parse)

    fun summary() = tags.firstNotNullOfOrNull(SummaryTag::parse)

    fun price() = tags.firstNotNullOfOrNull(PriceTag::parse)

    /** Where the item is, in words. Null when the listing points at a collection instead: see [locationCollection]. */
    fun location() = tags.firstNotNullOfOrNull(LocationTag::parse)

    /** The kind-30405 collection whose location this listing takes as its own (`location`). */
    fun locationCollection(): Address? = tags.firstNotNullOfOrNull(CollectionReference::parseLocation)

    fun geohash() = tags.geohash()

    /** The kind-30405 collection whose geohash this listing takes as its own (`g`). */
    fun geohashCollection(): Address? = tags.firstNotNullOfOrNull(CollectionReference::parseGeohash)

    // The Open Markets product tags (the e-commerce extension NIP-99 links to).

    fun productType() = tags.productType()

    fun visibility() = tags.visibility()

    fun isHidden() = tags.isHidden()

    fun stock() = tags.stock()

    fun specs() = tags.specs()

    fun weight(): WeightTag? = tags.weight()

    /** The item's own size, for shipping (`dim`). */
    fun packageSize(): PackageSizeTag? = tags.packageSize()

    /**
     * The older listing this one says it replaces (`supersedes`); null when it names itself. A claim:
     * when another author wrote that listing nothing proves it, and following a chain can loop.
     */
    fun supersedes(): Address? = tags.supersedes()?.takeIf { it != address() }

    /** [supersedes] as an address id. */
    fun supersededAddressId(): String? = supersedes()?.toValue()

    /** The software that wrote the listing (NIP-89), when it says. */
    fun client() = tags.client().firstOrNull()

    fun shippingOptions() = tags.shippingOptions()

    /** The kind-30405 collections this product names with `a` tags. */
    fun collections(): List<Address> = tags.addressesOfKind(ProductCollectionEvent.KIND)

    /**
     * The `variable` product a variation belongs to (the spec allows exactly one such `a`). Null on
     * anything but a variation, and never the listing itself: other apps tag a listing's own address.
     */
    fun parentProduct(): Address? {
        if (productType()?.isVariation() != true) return null
        val self = address()
        return tags.addressesOfKind(KIND).firstOrNull { it != self }
    }

    override fun publishedAt(): Long? {
        val publishedAt = tags.firstNotNullOfOrNull(PublishedAtTag::parse)

        if (publishedAt == null) return null

        // removes posts in the future.
        return if (publishedAt <= createdAt) {
            publishedAt
        } else {
            null
        }
    }

    fun categories() = tags.hashtags()

    /**
     * Whether it has a title, a price and a picture, which is what feeds that show pictures want.
     * Neither NIP-99 nor Open Markets asks for a picture: use [isPurchasable] to decide whether a
     * listing can be bought and [problems] to check it against the spec.
     */
    fun isWellFormed() = tags.containsAllTagNamesWithValues(REQUIRED_FIELDS)

    /** Everything about the listing that breaks the Open Markets rules; empty when it is well formed. */
    fun problems(): List<OpenMarketsProblem> {
        val collector = ProblemCollector(tags)
        collector.exactlyOne(DTag.TAG_NAME) { !it.getOrNull(1).isNullOrEmpty() }
        collector.exactlyOne(TitleTag.TAG_NAME) { TitleTag.parse(it)?.isNotBlank() == true }
        collector.exactlyOne(PriceTag.TAG_NAME) { PriceTag.parse(it)?.let { price -> price.hasValidAmount() && price.hasValidCurrency() } == true }
        collector.atMostOne(SummaryTag.TAG_NAME) { true }
        collector.atMostOne(PublishedAtTag.TAG_NAME) { PublishedAtTag.parse(it) != null }
        collector.atMostOne(StatusTag.TAG_NAME) { tag -> StatusTag.STATUS.entries.any { it.value == StatusTag.parse(tag) } }
        collector.atMostOne(LocationTag.TAG_NAME) { true }
        collector.atMostOne(GeoHashTag.TAG_NAME) { GeoHashTag.isTagged(it) || CollectionReference.parseGeohash(it) != null }
        collector.atMostOne(ProductTypeTag.TAG_NAME) { ProductTypeTag.isWellFormed(it) }
        collector.atMostOne(VisibilityTag.TAG_NAME) { VisibilityTag.parseVisibility(it) != null }
        collector.atMostOne(StockTag.TAG_NAME) { it.getOrNull(1)?.toDigitsLongOrNull() != null }
        collector.atMostOne(WeightTag.TAG_NAME) { WeightTag.parse(it)?.unit != null }
        collector.atMostOne(PackageSizeTag.TAG_NAME) { PackageSizeTag.parse(it)?.unit != null }
        collector.atMostOne(SupersedesTag.TAG_NAME) { SupersedesTag.parse(it) != null }
        collector.each(ProductImageTag.TAG_NAME) { ProductImageTag.parse(it) != null && ProductImageTag.hasValidOrder(it) }
        collector.each(ShippingOptionTag.TAG_NAME) { ShippingOptionTag.parse(it) != null }
        collector.each(ATag.TAG_NAME) { ATag.parseAddress(it) != null }

        val self = address()
        if (tags.supersedes() == self) collector.add(OpenMarketsProblem.SupersedesItself)
        if (productType()?.isVariation() == true && tags.addressesOfKind(KIND).count { it != self } != 1) {
            collector.add(OpenMarketsProblem.WrongParentCount)
        }
        return collector.problems()
    }

    /**
     * Whether a buyer can put it in an order: it has one `d`, one title and one readable price; it is
     * on sale (or in pre-order), neither hidden, sold nor out of stock; and it is not the `variable`
     * parent of other listings, which are what is bought. A picture is not needed. Says nothing about
     * how the seller takes orders. A tag that decides this and appears twice makes it false.
     */
    fun isPurchasable(): Boolean {
        // The cheap answers that settle most listings come first, the count of every tag last.
        val status = status()
        if (status != null && status != StatusTag.STATUS.ACTIVE.value) return false
        if (price()?.isPayable() != true || title().isNullOrBlank() || dTag().isEmpty()) return false
        if (isHidden() || tags.fastAny(StockTag::isNoneLeft) || productType()?.isVariable() == true) return false
        return SINGLE_FOR_PURCHASE.none { tags.countNamed(it) > 1 }
    }

    private fun PriceTag.isPayable() = hasValidAmount() && !currency.isNullOrBlank()

    fun imageMetas(): List<ProductImageMeta> {
        val images = productImages()
        val imetas = imetas()

        val imetaSet = imetas.associateBy { it.url }

        return images.map {
            val imeta = imetaSet[it.url]
            if (imeta != null) {
                ProductImageMeta.parse(imeta).let { meta -> if (meta.dimension == null) meta.copy(dimension = it.dimensions) else meta }
            } else {
                ProductImageMeta(it.url, dimension = it.dimensions)
            }
        }
    }

    companion object {
        const val KIND = 30402

        /** The tags [isPurchasable] reads, each of which has to say one thing only. */
        private val SINGLE_FOR_PURCHASE =
            listOf(
                DTag.TAG_NAME,
                TitleTag.TAG_NAME,
                PriceTag.TAG_NAME,
                StatusTag.TAG_NAME,
                VisibilityTag.TAG_NAME,
                StockTag.TAG_NAME,
                ProductTypeTag.TAG_NAME,
            )

        val REQUIRED_FIELDS = setOf(TitleTag.TAG_NAME, PriceTag.TAG_NAME, ImageTag.TAG_NAME)

        @OptIn(ExperimentalUuidApi::class)
        fun build(
            title: String,
            price: PriceTag,
            description: String,
            location: String? = null,
            condition: ConditionTag.CONDITION? = null,
            images: List<String>? = null,
            status: StatusTag.STATUS = StatusTag.STATUS.ACTIVE,
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ClassifiedsEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, description, createdAt) {
            dTag(dTag)
            title(title)
            price(price)
            status(status)

            condition?.let { condition(it) }
            location?.let { location(it) }
            images?.let { images(images) }

            initializer()
        }
    }
}
