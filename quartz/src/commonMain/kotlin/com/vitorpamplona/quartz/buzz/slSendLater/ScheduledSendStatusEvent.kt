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
package com.vitorpamplona.quartz.buzz.slSendLater

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The relay's report of how a **send later** ended (NIP-SL, `kind:30361`), signed with its NIP-11
 * `self` key and readable only by the author named in `p`. Clients accept it only from that key.
 *
 * Tags: `d` = `<author>:<send id>`, `p` = author, `status` ([STATUS_SENT], [STATUS_MISSED],
 * [STATUS_FAILED], [STATUS_CANCELLED]), an optional `reason` for failed or cancelled, `generation`
 * (the one that ended), `e` (the stored message, only for sent) and a NIP-40 `expiration`.
 * The author's own cancel gets no status: the cancel is the record.
 */
@Immutable
class ScheduledSendStatusEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    /** The author the status is for (`p`). */
    fun author(): HexKey? = tags.firstTagValue("p")

    /** The send id: the part of `d` after the author's key. */
    fun sendId(): String? = dTag().substringAfter(':', "").ifEmpty { null }

    fun status(): String? = tags.firstTagValue("status")

    /** The reason of a failed or cancelled send; an unknown code counts as no reason. */
    fun reason(): String? = tags.firstTagValue("reason")

    fun generation(): Long? = tags.firstTagValue(ScheduledSendEvent.GENERATION_TAG)?.toLongOrNull()

    /** The id of the stored message, for a sent send. */
    fun messageId(): HexKey? = tags.firstTagValue("e")

    fun isSent() = status() == STATUS_SENT

    companion object {
        const val KIND = 30361
        const val STATUS_SENT = "sent"
        const val STATUS_MISSED = "missed"
        const val STATUS_FAILED = "failed"
        const val STATUS_CANCELLED = "cancelled"

        /** The `d` of the status of [author]'s send [sendId]. */
        fun dFor(
            author: HexKey,
            sendId: String,
        ) = "${author.lowercase()}:$sendId"

        /**
         * The status the relay signs when [author]'s send [sendId] ends at [generation], in the shape
         * block/buzz's NIP-SL writes: [messageId] only for [STATUS_SENT], [reason] only for a failed
         * or cancelled send, and the NIP-40 [expiresAt] the relay keeps it until. Quartz reads this
         * kind; the builder is for tests, relays and tools.
         */
        fun build(
            author: HexKey,
            sendId: String,
            status: String,
            generation: Long,
            messageId: HexKey? = null,
            reason: String? = null,
            expiresAt: Long? = null,
            createdAt: Long = TimeUtils.now(),
        ) = eventTemplate<ScheduledSendStatusEvent>(KIND, "", createdAt) {
            dTag(dFor(author, sendId))
            add(arrayOf("p", author.lowercase()))
            add(arrayOf("status", status))
            reason?.let { add(arrayOf("reason", it)) }
            add(arrayOf(ScheduledSendEvent.GENERATION_TAG, generation.toString()))
            messageId?.let { add(arrayOf("e", it)) }
            expiresAt?.let { expiration(it) }
        }
    }
}
