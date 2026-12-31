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
import com.vitorpamplona.quartz.nip99Classifieds.ProblemCollector
import com.vitorpamplona.quartz.nip99Classifieds.countNamed
import com.vitorpamplona.quartz.nip99Classifieds.onlyOne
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

    /**
     * The request's own expiry, in Unix seconds. An invoice in it may end sooner: see [expiresAt].
     * Null when it has none, and when it is repeated or not a time ([hasInvalidExpiration]).
     */
    fun requestExpiration(): Long? = tags.onlyOne(ExpirationTag.TAG_NAME, ExpirationTag::parse)

    /** Whether it says when it ends in a way nobody can read: twice, or not as a time. It must not be paid. */
    fun hasInvalidExpiration(): Boolean = requestExpiration() == null && tags.countNamed(ExpirationTag.TAG_NAME) > 0

    /** When [option] stops being payable: the earliest of the request's expiry and its invoice's own. */
    fun expiresAt(option: PaymentOptionTag): Long? {
        val request = requestExpiration()
        val invoice = option.invoice()?.expiresAt()
        return if (request != null && invoice != null) minOf(request, invoice) else request ?: invoice
    }

    /** Whether [option] has ended. False also when nobody can tell: [optionProblems] says so. */
    fun isExpired(
        option: PaymentOptionTag,
        now: Long = TimeUtils.now(),
    ): Boolean = expiresAt(option)?.let { it <= now } ?: false

    /**
     * Why [option] must not be paid for this request, or nothing. The request needs one readable
     * amount and must not have ended. An invoice has to be a Bitcoin mainnet BOLT11 one, for exactly
     * [amountInSats], still payable; a Bitcoin address, a mainnet one. A Lightning address is only
     * well formed here: the invoice it returns goes through [checkInvoice].
     *
     * What Quartz cannot check (ecash, fiat, LNURL, BOLT12, media it does not know) is never
     * empty: it has [PaymentProblem.NOT_CHECKABLE], and the user decides.
     */
    fun optionProblems(
        option: PaymentOptionTag,
        now: Long = TimeUtils.now(),
    ): Set<PaymentProblem> {
        val amount = amountInSats()
        val problems = LinkedHashSet<PaymentProblem>()
        if (hasInvalidExpiration()) problems.add(PaymentProblem.INVALID_EXPIRATION)
        val invoice = option.bolt11()
        if (invoice != null) {
            problems.addAll(checkInvoice(invoice, amount, now, requestExpiration()))
        } else {
            if (amount == null) problems.add(PaymentProblem.NO_AMOUNT)
            if (isExpired(option, now)) problems.add(PaymentProblem.EXPIRED)
            problems.addAll(checkDestination(option, amount))
        }
        return problems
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
