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
import com.vitorpamplona.quartz.nip99Classifieds.isListing
import com.vitorpamplona.quartz.nip99Classifieds.listingId
import com.vitorpamplona.quartz.utils.ensure

/**
 * Open Markets `["supersedes", <30402:pubkey:d>]`: the listing this one says it replaces. Advisory:
 * it moves no reviews, deletes nothing and proves nothing about another author's listing.
 */
class SupersedesTag {
    companion object {
        const val TAG_NAME = "supersedes"

        fun isTag(tag: Array<String>) = parse(tag) != null

        /** Null unless it names a listing by a real key: in another spelling a listing could name itself. */
        fun parse(tag: Array<String>): Address? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(AddressSerializer.isAddressShape(tag[1])) { return null }
            return Address.parse(tag[1])?.takeIf { it.isListing() }
        }

        fun parseAddressId(tag: Array<String>): String? = parse(tag)?.toValue()

        fun assemble(listing: Address) = arrayOf(TAG_NAME, listingId(listing))
    }
}
