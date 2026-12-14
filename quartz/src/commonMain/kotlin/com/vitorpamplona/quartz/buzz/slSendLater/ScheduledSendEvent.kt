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
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.buzz.erReminders.tags.NotBeforeTag
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Buzz **send later** instruction (NIP-SL, `kind:30360`, author-only, addressable by
 * `(author, 30360, d)`): the author signs a message dated `T` ahead of time and hands it to the
 * relay in [content]; at `T` the relay checks the author may still post and stores it like any
 * other event. The relay never holds the author's key.
 *
 * Tags, each exactly once (any other tag but one `alt` makes it malformed):
 * - `d`: the send id, 16 random bytes as 32 lowercase hex characters ([newSendId]);
 * - `not_before`: `T`, which MUST equal the message's `created_at`;
 * - `generation`: the version of the send, from `1`; every change publishes the next one.
 *
 * A **cancel** is the next generation with empty content and no `not_before` ([buildCancel]).
 * Ground truth: `docs/nips/NIP-SL.md`, `buzz-relay/src/handlers/scheduled_send.rs`.
 */
@Immutable
class ScheduledSendEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    override fun isContentEncoded() = true

    /** The send id (`d`). */
    fun sendId(): String = dTag()

    /** `T`, when the relay posts the message; null on a cancel. */
    fun notBefore(): Long? = tags.firstNotNullOfOrNull(NotBeforeTag::parse)

    /** The generation of this instruction, or null when malformed. */
    fun generation(): Long? = tags.firstTagValue(GENERATION_TAG)?.toLongOrNull()

    /** A cancel: no message, no `not_before`. */
    fun isCancel(): Boolean = content.isEmpty() && notBefore() == null

    /** The signed message this instruction holds, or null on a cancel or a malformed one. */
    fun message(): Event? = if (content.isEmpty()) null else Event.fromJsonOrNull(content)

    /** The `d` of the relay's status for this send (`<author>:<send id>`). */
    fun statusAddressD(): String = ScheduledSendStatusEvent.dFor(pubKey, sendId())

    companion object {
        const val KIND = 30360
        const val GENERATION_TAG = "generation"
        const val ALT_DESCRIPTION = "A message scheduled to post later"

        /** A fresh send id: 16 bytes from a secure random source, 32 lowercase hex characters. */
        fun newSendId(): String = Hex.encode(RandomInstance.bytes(16))

        /**
         * The instruction that holds [message] (already signed, dated `T`) at generation
         * [generation] of send [sendId]. [createdAt] must win NIP-01 ordering against the stored
         * generation: the current time, or the stored `created_at` plus one when that is later.
         */
        fun build(
            message: Event,
            sendId: String = newSendId(),
            generation: Long = 1,
            createdAt: Long = TimeUtils.now(),
        ) = eventTemplate<ScheduledSendEvent>(KIND, message.toJson(), createdAt) {
            dTag(sendId)
            add(NotBeforeTag.assemble(message.createdAt))
            add(arrayOf(GENERATION_TAG, generation.toString()))
            alt(ALT_DESCRIPTION)
        }

        /** The author's cancel of send [sendId]: the next [generation], empty content. */
        fun buildCancel(
            sendId: String,
            generation: Long,
            createdAt: Long = TimeUtils.now(),
        ) = eventTemplate<ScheduledSendEvent>(KIND, "", createdAt) {
            dTag(sendId)
            add(arrayOf(GENERATION_TAG, generation.toString()))
            alt(ALT_DESCRIPTION)
        }
    }
}
