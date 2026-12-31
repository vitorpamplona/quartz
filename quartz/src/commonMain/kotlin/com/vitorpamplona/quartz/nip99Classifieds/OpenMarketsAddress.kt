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
import com.vitorpamplona.quartz.nip99Classifieds.orders.isPubKey

// Literals rather than the classes' KINDs: those classes import the tags that import this.
private const val LISTING_KIND = 30402
private const val COLLECTION_KIND = 30405

/** A kind-30402 listing with a name, by a key written as NIP-01 does. */
internal fun Address.isListing() = kind == LISTING_KIND && dTag.isNotBlank() && isPubKey(pubKeyHex)

/** The address as a tag's value; throws for one no reader would take for a listing. */
internal fun listingId(address: Address): String {
    require(address.isListing()) { "Not a listing: ${address.toValue()}" }
    return address.toValue()
}

/** The address as a tag's value; throws for one no reader would take for a collection. */
internal fun collectionId(address: Address): String {
    require(address.kind == COLLECTION_KIND && isPubKey(address.pubKeyHex)) { "Not a collection: ${address.toValue()}" }
    return address.toValue()
}
