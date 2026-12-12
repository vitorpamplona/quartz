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
package com.vitorpamplona.quartz.nip51Lists

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

/**
 * The decrypted private tags of a user's own lists: read before asking the signer, and filled with
 * the plaintext of each version the client signs ([put]), so that version is never decrypted.
 *
 * The list builders that take one (`MuteListEvent.add(…, cache)` and the like) build the next
 * version on the plaintext held here instead of decrypting the earlier version again, and [put] the
 * new version's. With a remote signer (NIP-46, NIP-55) each decryption is a round trip: an edit
 * then costs an encryption and a signature instead of two more decryptions.
 *
 * Implemented by [PrivateTagArrayEventCache] (lists and sets) and
 * [PrivateReplaceableTagArrayEventCache] (the bookmark lists).
 */
interface PrivateTagsCache<T : Event> {
    /** The private tags already decrypted or put, without asking the signer. */
    fun cachedPrivateTags(event: T): TagArray?

    /** The private tags, decrypted by the signer and kept if they weren't yet; null if they can't be. */
    suspend fun privateTags(event: T): TagArray?

    /** Remembers that [event], just signed here, holds [privateTags]: it is never decrypted. */
    fun put(
        event: T,
        privateTags: TagArray,
    )
}

/**
 * [earlierVersion]'s private tags to build its next version on: none when it has no encrypted part,
 * else what [PrivateTagsCache] holds or the signer decrypts. Throws, as the builders do, when they
 * can't be read: building without them would drop every private item.
 */
suspend fun <T : Event> PrivateTagsCache<T>.privateTagsForEdit(earlierVersion: T): TagArray {
    if (earlierVersion.content.isBlank()) return emptyArray()
    return privateTags(earlierVersion) ?: throw SignerExceptions.UnauthorizedDecryptionException()
}

/**
 * Puts [newVersion], which copied [earlierVersion]'s encrypted part as it is (an edit of the public
 * tags only), under the private tags already held for [earlierVersion]. Returns [newVersion].
 */
fun <T : Event> PrivateTagsCache<T>.carryPrivateTags(
    earlierVersion: T,
    newVersion: T,
): T {
    if (newVersion.content == earlierVersion.content) cachedPrivateTags(earlierVersion)?.let { put(newVersion, it) }
    return newVersion
}
