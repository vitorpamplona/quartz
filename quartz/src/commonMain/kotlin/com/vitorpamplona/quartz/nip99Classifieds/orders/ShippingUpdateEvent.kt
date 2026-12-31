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
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.EtaTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatusTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.TrackingTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.CarrierTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Where a package is (kind 16, `type` 4), as the merchant says it. It is independent of the order's
 * own state: `delivered` does not complete an order and `exception` does not cancel it.
 *
 * Not searchable: see [OrderMessageEvent].
 */
@Immutable
class ShippingUpdateEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : OrderMessageEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    override fun usualAuthor() = OrderRole.MERCHANT

    /** The status; null when it is not one Quartz knows ([statusCode] still has it), absent or repeated. */
    fun status(): ShippingStatus? = ShippingStatus.of(statusCode())

    /** The status as written. Show an unknown one as unsupported, never as a known one. */
    fun statusCode(): String? = tags.statusCode()

    /** The carrier's tracking number. The merchant typed it: do not open it as a link unchecked. */
    fun tracking(): String? = tags.firstNotNullOfOrNull(TrackingTag::parse)

    fun carrier(): String? = tags.firstNotNullOfOrNull(CarrierTag::parse)

    /** When the package should arrive, in Unix seconds. */
    fun eta(): Long? = tags.firstNotNullOfOrNull(EtaTag::parse)

    override fun collectProblems(collector: ProblemCollector) {
        collector.exactlyOne(MessageTypeTag.TAG_NAME) { MessageTypeTag.parse(it) == TYPE }
        collector.exactlyOne(ShippingStatusTag.TAG_NAME) { ShippingStatus.of(ShippingStatusTag.parse(it)) != null }
        collector.atMostOne(TrackingTag.TAG_NAME) { TrackingTag.parse(it) != null }
        collector.atMostOne(CarrierTag.TAG_NAME) { CarrierTag.parse(it) != null }
        collector.atMostOne(EtaTag.TAG_NAME) { EtaTag.parse(it) != null }
    }

    companion object {
        /** The `type` of a shipping update. */
        const val TYPE = "4"

        const val SUBJECT = "shipping-info"

        fun build(
            buyer: PTag,
            orderId: String,
            status: ShippingStatus,
            tracking: String? = null,
            carrier: String? = null,
            eta: Long? = null,
            message: String = "",
            subject: String = SUBJECT,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ShippingUpdateEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, message, createdAt) {
            envelope(buyer, subject, orderId)
            messageType(TYPE)
            status(status)
            tracking?.let { tracking(it) }
            carrier?.let { carrier(it) }
            eta?.let { eta(it) }
            initializer()
        }
    }
}
