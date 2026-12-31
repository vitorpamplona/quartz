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
package com.vitorpamplona.quartz.nip59Giftwrap.rumors

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.OptimizedSerializable
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.kotlinSerialization.RumorKSerializer
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.Serializable

@Immutable
@Serializable(with = RumorKSerializer::class)
class Rumor(
    val id: HexKey?,
    val pubKey: HexKey?,
    val createdAt: Long?,
    val kind: Int?,
    val tags: Array<Array<String>>?,
    val content: String?,
) : OptimizedSerializable {
    /**
     * This rumor as the event its [event] seal proves: by the seal's author, with a recomputed id.
     *
     * @throws IllegalArgumentException for an Open Markets order message whose `pubkey` is missing
     * or not the seal's: money and addresses are not worth guessing over.
     */
    fun mergeWith(event: SealEvent): Event {
        val newPubKey = event.pubKey // forces to be the pubkey of the seal to make sure impersonators don't impersonate
        val newCreatedAt = if (createdAt != null && createdAt > MIN_CREATED_AT) createdAt else event.createdAt
        val newKind = kind ?: -1
        // Only the seal's `expiration` speaks for the rumor (it expires with its seal). Any other tag
        // on a seal is a leak from the client that sealed it, not something the author wrote. A rumor
        // with its own keeps it alone: that one is read first anyway, and a second one would make a
        // payment request carry its singleton `expiration` twice.
        // An order message never takes it: there it is when a payment stops being possible, which the
        // merchant did not say.
        val rumorTags = tags ?: emptyArray()
        val isOrder = OrderMessageEvent.isOrderRumor(newKind, rumorTags)
        // Reading it as the seal's author would turn somebody else's words into that author's order.
        require(!isOrder || pubKey == newPubKey) { "An order message by $pubKey in a seal by $newPubKey" }
        val newTags =
            if (isOrder || rumorTags.expiration() != null) {
                rumorTags
            } else {
                rumorTags + event.tags.filter { it.size > 1 && it[0] == ExpirationTag.TAG_NAME }
            }
        val newContent = content ?: ""
        // Always computed, never taken from the rumor: it is unsigned, so a claimed id could be any
        // public event's, and the rumor would then shadow that event in the cache. Hashed over the
        // rumor's own tags, as the sender did, not the seal's (an `expiration`) merged in above.
        val newID = EventHasher.hashId(newPubKey, newCreatedAt, newKind, tags ?: emptyArray(), newContent)
        val sig = ""

        return EventFactory.create(newID, newPubKey, newCreatedAt, newKind, newTags, newContent, sig)
    }

    /**
     * This rumor as [pubKey]'s own, ready for [SealEvent.create]: the author becomes [pubKey] and
     * the id is computed again. For an unsigned event from outside (a template, another author's
     * event): a seal proves only its own author, so a receiver reads whatever it carries as
     * written by them, and an id or `pubkey` that says otherwise is dropped as a forgery.
     *
     * A missing [createdAt] becomes [defaultCreatedAt], missing tags and content are empty.
     *
     * @throws IllegalArgumentException when the rumor has no kind.
     */
    fun authoredBy(
        pubKey: HexKey,
        defaultCreatedAt: Long = TimeUtils.now(),
    ): Rumor {
        val kind = requireNotNull(kind) { "A rumor needs a kind" }
        val createdAt = createdAt?.takeIf { it > MIN_CREATED_AT } ?: defaultCreatedAt
        val tags = tags ?: emptyArray()
        val content = content ?: ""
        return Rumor(EventHasher.hashId(pubKey, createdAt, kind, tags, content), pubKey, createdAt, kind, tags, content)
    }

    companion object {
        /** A `created_at` up to here is a placeholder, not a date. */
        private const val MIN_CREATED_AT = 1000L

        fun fromJson(json: String): Rumor = OptimizedJsonMapper.fromJsonToRumor(json)

        fun toJson(event: Rumor): String = OptimizedJsonMapper.toJson(event)

        fun create(event: Event): Rumor = Rumor(event.id, event.pubKey, event.createdAt, event.kind, event.tags, event.content)
    }
}
