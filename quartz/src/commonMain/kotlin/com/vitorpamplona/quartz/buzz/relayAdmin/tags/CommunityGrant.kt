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
package com.vitorpamplona.quartz.buzz.relayAdmin.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/**
 * A Buzz community **grant**: an area of community authority an owner or admin appoints a member
 * to, independent of the member's role (`owner` / `admin` / `member`) and of every channel role.
 * Today the relay knows one, [MAINTAINER] (curates the community's channels); unknown names are
 * kept as strings so a later grant round-trips.
 *
 * Relays that support grants advertise [NIP11_EXTENSION] in NIP-11 `supported_extensions`.
 * Ground truth: `buzz-core/src/community.rs` (`CommunityGrant`), NOSTR.md "Community maintainers".
 */
object CommunityGrant {
    /** Identifies a community channel curator. */
    const val MAINTAINER = "maintainer"

    /** The NIP-11 `supported_extensions` entry of relays that store and publish grants. */
    const val NIP11_EXTENSION = "buzz-community-maintainers"

    /** Every grant the relay knows, in its roster order. */
    val ALL = listOf(MAINTAINER)
}

/**
 * The `grant` tag of a kind:9034 set-grant command: `["grant", <grant>, "true"|"false"]`.
 * `true` appoints, `false` revokes. The relay refuses a 9034 with none or more than one.
 */
data class SetGrantTag(
    val grant: String,
    val enabled: Boolean,
) {
    companion object {
        const val TAG_NAME = "grant"

        fun parse(tag: Array<String>): SetGrantTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            val enabled =
                when (tag[2]) {
                    "true" -> true
                    "false" -> false
                    else -> return null
                }
            return SetGrantTag(tag[1], enabled)
        }

        fun assemble(
            grant: String,
            enabled: Boolean,
        ) = arrayOf(TAG_NAME, grant, enabled.toString())
    }
}
