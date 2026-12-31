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
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatusTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Where an order stands (kind 16, `type` 3), as the merchant says it. A buyer may send only
 * `cancelled`. Cancelling an order already paid records a wish; it returns no money.
 *
 * Not searchable: see [OrderMessageEvent].
 */
@Immutable
class OrderStatusEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : OrderMessageEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    override fun usualAuthor() = OrderRole.MERCHANT

    /** The status; null when it is not one Quartz knows ([statusCode] still has it), absent or repeated. */
    fun status(): OrderStatus? = OrderStatus.of(statusCode())

    /** The status as written. Show an unknown one as unsupported, never as a known one. */
    fun statusCode(): String? = tags.statusCode()

    fun isCancellation(): Boolean = status() == OrderStatus.CANCELLED

    override fun isAuthorizedIn(key: OrderKey): Boolean =
        isBetweenPartiesOf(key) &&
            status() != null &&
            (key.roleOf(pubKey) == OrderRole.MERCHANT || isCancellation())

    override fun collectProblems(collector: ProblemCollector) {
        collector.exactlyOne(MessageTypeTag.TAG_NAME) { MessageTypeTag.parse(it) == TYPE }
        collector.exactlyOne(OrderStatusTag.TAG_NAME) { OrderStatus.of(OrderStatusTag.parse(it)) != null }
    }

    companion object {
        /** The `type` of a status update. */
        const val TYPE = "3"

        const val SUBJECT = "order-info"

        /** [recipient] is the other side: the buyer when the merchant writes, the merchant when the buyer cancels. */
        fun build(
            recipient: PTag,
            orderId: String,
            status: OrderStatus,
            message: String = "",
            subject: String = SUBJECT,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<OrderStatusEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, message, createdAt) {
            envelope(recipient, subject, orderId)
            messageType(TYPE)
            status(status)
            initializer()
        }
    }
}
