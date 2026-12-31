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

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip23LongContent.tags.PublishedAtTag
import com.vitorpamplona.quartz.nip23LongContent.tags.SummaryTag
import com.vitorpamplona.quartz.nip23LongContent.tags.TitleTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.CollectionReference
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PackageSizeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductImageTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StockTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SupersedesTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.WeightTag

fun TagArrayBuilder<ClassifiedsEvent>.title(title: String) = addUnique(TitleTag.assemble(title))

fun TagArrayBuilder<ClassifiedsEvent>.summary(summary: String) = addUnique(SummaryTag.assemble(summary))

fun TagArrayBuilder<ClassifiedsEvent>.location(location: String) = addUnique(LocationTag.assemble(location))

fun TagArrayBuilder<ClassifiedsEvent>.image(imageUrl: String) = add(ImageTag.assemble(imageUrl))

fun TagArrayBuilder<ClassifiedsEvent>.images(imageUrls: List<String>) = addAll(imageUrls.map { ImageTag.assemble(it) })

fun TagArrayBuilder<ClassifiedsEvent>.productImages(images: List<ProductImageTag>) = addAll(images.map { it.toTagArray() })

fun TagArrayBuilder<ClassifiedsEvent>.weight(weight: WeightTag) = addUnique(weight.toTagArray())

fun TagArrayBuilder<ClassifiedsEvent>.packageSize(size: PackageSizeTag) = addUnique(size.toTagArray())

/** Names the listing this one replaces. It has to have another `d`: a listing cannot replace itself. */
fun TagArrayBuilder<ClassifiedsEvent>.supersedes(listing: Address) = addUnique(SupersedesTag.assemble(listing))

/** Takes the location of [collection] (kind 30405) as this listing's own. */
fun TagArrayBuilder<ClassifiedsEvent>.locationOf(collection: Address) = addUnique(CollectionReference.assembleLocation(collection))

/** Takes the geohash of [collection] (kind 30405) as this listing's own. */
fun TagArrayBuilder<ClassifiedsEvent>.geohashOf(collection: Address) = addUnique(CollectionReference.assembleGeohash(collection))

/** Puts the listing in [collections] (kind 30405). */
fun TagArrayBuilder<ClassifiedsEvent>.collections(collections: List<Address>) = addAll(collections.map { ATag.assemble(collectionId(it), null) })

/** The `variable` listing a variation belongs to. A variation names exactly one. */
fun TagArrayBuilder<ClassifiedsEvent>.parentProduct(parent: Address) = add(ATag.assemble(listingId(parent), null))

fun TagArrayBuilder<ClassifiedsEvent>.condition(condition: ConditionTag.CONDITION) = addUnique(condition.toTagArray())

fun TagArrayBuilder<ClassifiedsEvent>.status(status: StatusTag.STATUS) = addUnique(status.toTagArray())

fun TagArrayBuilder<ClassifiedsEvent>.price(price: PriceTag) = addUnique(price.toTagArray())

fun TagArrayBuilder<ClassifiedsEvent>.publishedAt(publishedAt: Long) = addUnique(PublishedAtTag.assemble(publishedAt))

fun TagArrayBuilder<ClassifiedsEvent>.geohash(geohash: String) = addUnique(GeoHashTag.assembleSingle(geohash))

fun TagArrayBuilder<ClassifiedsEvent>.productType(
    type: ProductType,
    format: ProductFormat?,
) = addUnique(ProductTypeTag.assemble(type, format))

fun TagArrayBuilder<ClassifiedsEvent>.visibility(visibility: VisibilityTag.VISIBILITY) = addUnique(visibility.toTagArray())

fun TagArrayBuilder<ClassifiedsEvent>.stock(quantity: Long) = addUnique(StockTag.assemble(quantity))

fun TagArrayBuilder<ClassifiedsEvent>.specs(specs: List<SpecTag>) = addAll(specs.map { it.toTagArray() })

fun TagArrayBuilder<ClassifiedsEvent>.shippingOptions(options: List<ShippingOptionTag>) = addAll(options.map { it.toTagArray() })
