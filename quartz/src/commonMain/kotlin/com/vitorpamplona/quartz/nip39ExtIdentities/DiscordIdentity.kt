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
 * NIP-39 `discord`: [identity] is the username, and [proof] is `<guild>/<channel>/<message>`, a
 * message by it. Only members of that server can read the message, so a client outside it can't
 * verify the claim.
 */
class DiscordIdentity(
    identity: String,
    proof: String,
) : IdentityClaimTag(identity, proof) {
    override fun toProofUrl() = "https://discord.com/channels/$proof"

    override fun platform() = platform

    companion object {
        val platform = "discord"

        private const val CHANNELS_URL = "https://discord.com/channels/"

        /**
         * Reads the [username] and the message link Discord copies,
         * `https://discord.com/channels/<guild>/<channel>/<message>`: the link doesn't name the
         * user, so it can't be read alone. Null when either is missing or the link is another one.
         */
        fun parseProofUrl(
            username: String,
            proofUrl: String,
        ): DiscordIdentity? {
            val name = username.trim().removePrefix("@").lowercase()
            val url = proofUrl.trim()
            if (name.isEmpty() || ':' in name || !url.startsWith(CHANNELS_URL)) return null
            val ids =
                url
                    .removePrefix(CHANNELS_URL)
                    .substringBefore('?')
                    .trimEnd('/')
                    .split("/")
            if (ids.size != 3 || ids.any { id -> id.isEmpty() || id.any { it !in '0'..'9' } }) return null
            return DiscordIdentity(name, ids.joinToString("/"))
        }
    }
}
