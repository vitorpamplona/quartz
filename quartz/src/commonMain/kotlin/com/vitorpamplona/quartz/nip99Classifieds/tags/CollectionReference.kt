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
package com.vitorpamplona.quartz.nip99Classifieds.tags

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressSerializer
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip99Classifieds.collectionId
import com.vitorpamplona.quartz.utils.ensure

/**
 * A product's `location` or `g` that points at a kind-30405 collection instead of saying where it
 * is: the product is wherever the collection says it is.
 */
object CollectionReference {
    private const val COLLECTION_KIND = "30405"

    fun isReference(value: String): Boolean = AddressSerializer.isOfKind(value, COLLECTION_KIND) && AddressSerializer.isAddressShape(value)

    fun parseLocation(tag: Array<String>): Address? = parse(tag, LocationTag.TAG_NAME)

    fun parseGeohash(tag: Array<String>): Address? = parse(tag, GeoHashTag.TAG_NAME)

    private fun parse(
        tag: Array<String>,
        tagName: String,
    ): Address? {
        ensure(tag.has(1)) { return null }
        ensure(tag[0] == tagName) { return null }
        ensure(isReference(tag[1])) { return null }
        return Address.parse(tag[1])
    }

    fun assembleLocation(collection: Address) = arrayOf(LocationTag.TAG_NAME, collectionId(collection))

    fun assembleGeohash(collection: Address) = arrayOf(GeoHashTag.TAG_NAME, collectionId(collection))
}
