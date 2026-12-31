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
package com.vitorpamplona.quartz.nip99Classifieds.orders

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.client
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import kotlin.concurrent.Volatile

/**
 * A private message about an Open Markets order: kind 16, told apart by its `type` tag, or a
 * kind-17 payment receipt. They are unsigned rumors that only travel inside NIP-17 gift wraps
 * (`NIP17Factory.createOrderNIP17`), so they are direct messages like a kind 14 and must never be
 * published. The author writes to the one user in `p`.
 *
 * Kinds 16 and 17 belong to NIP-18 and NIP-25 on relays: only an event with no signature and the
 * tags of [isOrderMessage] or [isPaymentReceipt] parses as one of these classes. Everything else
 * stays a `GenericRepostEvent` or an `ExternalReactionEvent`.
 *
 * Its author is proven by the seal alone. `SealEvent.unsealThrowing` and `Rumor.mergeWith` refuse an
 * order rumor whose own `pubkey` is not the seal's, with an [IllegalArgumentException]
 * (`unsealOrNull` answers null): it is a forgery, or another client's mistake, and not an order.
 *
 * Not searchable: they hold names, addresses, invoices and bearer money.
 */
@Immutable
abstract class OrderMessageEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    kind: Int,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseDMGroupEvent(id, pubKey, createdAt, kind, tags, content, sig) {
    // Checked several times for a message each time its conversation is read.
    @Volatile private var recipientCache: HexKey? = null

    @Volatile private var recipientParsed = false

    /** The one user this message is addressed to (`p`); null when it names none, several, or a bad key. */
    fun recipient(): HexKey? {
        if (recipientParsed) return recipientCache
        val recipient = tags.orderRecipient()
        recipientCache = recipient
        recipientParsed = true
        return recipient
    }

    /** The raw `order` id; null when it is absent or repeated. Use [orderKey] to look an order up. */
    fun orderId(): String? = tags.orderId()

    fun subject(): String? = tags.firstNotNullOfOrNull(SubjectTag::parse)

    /** The software that wrote it (NIP-89), when it says. It proves nothing about who approved what. */
    fun client() = tags.client().firstOrNull()

    /** Which side of the order the author is on when this kind of message is used as the spec says. */
    protected abstract fun usualAuthor(): OrderRole

    /**
     * The order this message is about, reading the author as the role that normally sends it: the
     * buyer creates an order and sends receipts, the merchant sends the rest. A cancellation may
     * come from either side: see [orderKeys] and [orderKeyIn]. Null without one valid `p` and `order`.
     */
    fun orderKey(): OrderKey? = keyWithAuthorAs(usualAuthor())

    /**
     * Every order this message may be about: [orderKey] first, then the same id with the two roles
     * swapped. The message alone cannot say which: a buyer's cancellation and a merchant's look alike.
     * Only the order's creation settles it, so look these up ([orderKeysIn]).
     *
     * An id is unique among one buyer's orders with one merchant, and the other party can reuse it:
     * after `buyer:merchant:id`, a creation for `merchant:buyer:id` ([OrderKey.swapped]) would make
     * every later cancellation between them name two orders. Refuse such a creation.
     */
    open fun orderKeys(): List<OrderKey> {
        val usual = orderKey() ?: return emptyList()
        return listOf(usual, OrderKey(usual.merchant, usual.buyer, usual.orderId)).distinct()
    }

    /**
     * Every order among [orderKeys] that [isKnown], the author's usual role first. Two when both
     * parties created an order with the same id: then the message does not say which one it is about,
     * and must not change either without asking. Empty when none is known.
     */
    inline fun orderKeysIn(isKnown: (OrderKey) -> Boolean): List<OrderKey> = orderKeys().filter(isKnown)

    /**
     * The first of [orderKeysIn], or [orderKey] when none is known. It hides an ambiguous message: a
     * client that does not refuse an order whose [OrderKey.swapped] key it knows needs [orderKeysIn].
     */
    inline fun orderKeyIn(isKnown: (OrderKey) -> Boolean): OrderKey? = orderKeys().firstOrNull(isKnown) ?: orderKey()

    private fun keyWithAuthorAs(role: OrderRole): OrderKey? {
        val other = recipient() ?: return null
        val order = orderId() ?: return null
        return if (role == OrderRole.BUYER) OrderKey(pubKey, other, order) else OrderKey(other, pubKey, order)
    }

    /**
     * Whether the author may say this in the order [key]: the message is between its two parties,
     * and the author's side of it is allowed to send it. A message that is not authorized must not
     * change the order's state; keep it, and ignore it.
     */
    open fun isAuthorizedIn(key: OrderKey): Boolean = isBetweenPartiesOf(key) && key.roleOf(pubKey) == usualAuthor()

    /** Whether author and recipient are the buyer and the merchant of [key], and the order is that one. */
    fun isBetweenPartiesOf(key: OrderKey): Boolean {
        if (orderId() != key.orderId) return false
        val other = recipient() ?: return false
        return (pubKey == key.buyer && other == key.merchant) || (pubKey == key.merchant && other == key.buyer)
    }

    /** Everything about this message that breaks the spec; empty when it is well formed. */
    fun problems(): List<OpenMarketsProblem> {
        val collector = ProblemCollector(tags)
        collector.exactlyOne(PTag.TAG_NAME) { PTag.parseKey(it)?.let(::isPubKey) == true }
        collector.exactlyOne(SubjectTag.TAG_NAME) { SubjectTag.parse(it) != null }
        collector.exactlyOne(OrderTag.TAG_NAME) { OrderTag.parse(it) != null }
        collectProblems(collector)
        return collector.problems()
    }

    internal abstract fun collectProblems(collector: ProblemCollector)

    companion object {
        /** The kind of every message but the receipt; the same number as a NIP-18 generic repost. */
        const val KIND = 16

        /** The tags that make an unsigned kind 16 an order message: a `type` and an `order`. */
        fun isOrderMessage(tags: TagArray): Boolean = tags.fastAny(MessageTypeTag::isTag) && tags.fastAny(OrderTag::isTag)

        /** The tags that make an unsigned kind 17 a receipt: an `order` and a `payment`. */
        fun isPaymentReceipt(tags: TagArray): Boolean = tags.fastAny(OrderTag::isTag) && tags.fastAny(PaymentProofTag::isTag)

        /** Whether an unsigned event of this [kind] and [tags] is one of these messages. */
        internal fun isOrderRumor(
            kind: Int,
            tags: TagArray,
        ): Boolean =
            when (kind) {
                KIND -> isOrderMessage(tags)
                PaymentReceiptEvent.KIND -> isPaymentReceipt(tags)
                else -> false
            }

        /** The class for a kind-16 rumor [isOrderMessage] accepted, by its `type`. */
        internal fun ofType(
            id: HexKey,
            pubKey: HexKey,
            createdAt: Long,
            tags: TagArray,
            content: String,
            sig: HexKey,
        ): OrderMessageEvent =
            when (tags.messageType()) {
                OrderCreationEvent.TYPE -> OrderCreationEvent(id, pubKey, createdAt, tags, content, sig)
                PaymentRequestEvent.TYPE -> PaymentRequestEvent(id, pubKey, createdAt, tags, content, sig)
                OrderStatusEvent.TYPE -> OrderStatusEvent(id, pubKey, createdAt, tags, content, sig)
                ShippingUpdateEvent.TYPE -> ShippingUpdateEvent(id, pubKey, createdAt, tags, content, sig)
                else -> UnrecognizedOrderMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }
    }
}
