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
package com.vitorpamplona.quartz.nip39ExtIdentities

/**
 * NIP-39 `bluesky`: [identity] is the handle, without the leading `@` (`alice.bsky.social`), and
 * [proof] the record key of a post by it.
 */
class BlueskyIdentity(
    identity: String,
    proof: String,
) : IdentityClaimTag(identity, proof) {
    override fun toProofUrl() = "https://bsky.app/profile/$identity/post/$proof"

    override fun platform() = platform

    companion object {
        val platform = "bluesky"

        private const val PROFILE_URL = "https://bsky.app/profile/"

        /** Reads `https://bsky.app/profile/<handle>/post/<record key>`; null when it is anything else. */
        fun parseProofUrl(proofUrl: String): BlueskyIdentity? {
            val url = proofUrl.trim()
            if (!url.startsWith(PROFILE_URL)) return null
            val path =
                url
                    .removePrefix(PROFILE_URL)
                    .substringBefore('?')
                    .substringBefore('#')
                    .split("/")
            val handle = path[0].removePrefix("@").lowercase()
            val post = path.getOrNull(2)
            // A profile addressed by its DID has no handle, and its colons can't go in an `i` tag.
            if (handle.isEmpty() || ':' in handle || path.getOrNull(1) != "post" || post.isNullOrEmpty()) return null
            return BlueskyIdentity(handle, post)
        }
    }
}
