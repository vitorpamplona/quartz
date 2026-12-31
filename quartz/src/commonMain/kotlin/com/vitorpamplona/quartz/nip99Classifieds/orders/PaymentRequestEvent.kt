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
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.MessageTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAmountTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * What a merchant asks for an order (kind 16, `type` 2): the final total in sats and the ways to
 * pay it. The options are alternatives, not parts of one payment.
 *
 * `expiration` is when the offer to pay ends ([requestExpiration]), not when the message should
 * be deleted: keep it as the record of what was asked.
 *
 * Not searchable: see [OrderMessageEvent].
 */
@Immutable
class PaymentRequestEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : OrderMessageEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    override fun usualAuthor() = OrderRole.MERCHANT

    /**
     * Whether the buyer of [key] wrote it, through a service the merchant recommends. Such a request
     * is not the merchant's word on anything and must not be shown as if it were.
     */
    fun isServiceAssistedIn(key: OrderKey): Boolean = isBetweenPartiesOf(key) && key.roleOf(pubKey) == OrderRole.BUYER

    /** The final total, in sats. */
    fun amountInSats(): Long? = tags.orderAmount()

    /** The ways to pay, in the merchant's order, media Quartz does not know included. */
    fun paymentOptions(): List<PaymentOptionTag> = tags.paymentOptions()

    /** The request's own expiry, in Unix seconds. An invoice in it may end sooner: see [expiresAt]. */
    fun requestExpiration(): Long? = tags.expiration()

    /** When [option] stops being payable: the earliest of the request's expiry and its invoice's own. */
    fun expiresAt(option: PaymentOptionTag): Long? {
        val request = requestExpiration()
        val invoice = option.invoice()?.expiresAt()
        return if (request != null && invoice != null) minOf(request, invoice) else request ?: invoice
    }

    fun isExpired(
        option: PaymentOptionTag,
        now: Long = TimeUtils.now(),
    ): Boolean = expiresAt(option)?.let { it <= now } ?: false

    /**
     * Why [option] must not be paid for this request, or nothing. An invoice has to be a Bitcoin
     * mainnet BOLT11 one, for exactly [amountInSats], still payable. A Lightning address, a Bitcoin
     * address and a Cashu request are destinations: only their expiry is checked here, and the
     * invoice a Lightning address returns goes through [checkInvoice].
     */
    fun optionProblems(
        option: PaymentOptionTag,
        now: Long = TimeUtils.now(),
    ): Set<PaymentProblem> {
        val invoice = option.bolt11()
        if (invoice != null) return checkInvoice(invoice, amountInSats(), now, requestExpiration())
        return if (isExpired(option, now)) setOf(PaymentProblem.EXPIRED) else emptySet()
    }

    override fun collectProblems(collector: ProblemCollector) {
        collector.exactlyOne(MessageTypeTag.TAG_NAME) { MessageTypeTag.parse(it) == TYPE }
        collector.exactlyOne(OrderAmountTag.TAG_NAME) { OrderAmountTag.parse(it) != null }
        collector.atLeastOne(PaymentOptionTag.TAG_NAME) { PaymentOptionTag.parse(it) != null }
        collector.atMostOne(ExpirationTag.TAG_NAME) { ExpirationTag.parse(it) != null }
    }

    companion object {
        /** The `type` of a payment request. */
        const val TYPE = "2"

        const val SUBJECT = "order-payment"

        fun build(
            buyer: PTag,
            orderId: String,
            amountInSats: Long,
            options: List<PaymentOptionTag>,
            expiresAt: Long? = null,
            message: String = "",
            subject: String = SUBJECT,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<PaymentRequestEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, message, createdAt) {
            require(options.isNotEmpty()) { "A payment request needs a way to pay" }

            envelope(buyer, subject, orderId)
            messageType(TYPE)
            amount(amountInSats)
            paymentOptions(options)
            expiresAt?.let { requestExpiration(it) }
            initializer()
        }
    }
}
