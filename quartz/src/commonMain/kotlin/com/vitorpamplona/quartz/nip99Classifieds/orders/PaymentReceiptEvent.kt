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
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAmountTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A buyer's claim to have paid an order, with the evidence (kind 17). It settles nothing: the
 * merchant confirms the order only after checking the proof against their own wallet or node.
 *
 * An `ecash` or `lnurlcash` proof is bearer money: whoever reads it can spend it.
 *
 * Not searchable: see [OrderMessageEvent].
 */
@Immutable
class PaymentReceiptEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : OrderMessageEvent(id, pubKey, createdAt, KIND, tags, content, sig) {
    override fun usualAuthor() = OrderRole.BUYER

    /** What the buyer says they paid, in sats. */
    fun amountInSats(): Long? = tags.orderAmount()

    /** The evidence, in tag order, media Quartz does not know included. */
    fun paymentProofs(): List<PaymentProofTag> = tags.paymentProofs()

    /**
     * What is wrong with [proof] of a payment of [expectedSats], as far as it can be checked with no
     * network: a Lightning proof's invoice must be a mainnet one for exactly that amount and its
     * preimage must hash to the invoice's payment hash. Nothing wrong is not settlement: the
     * merchant still has to find that invoice among their own. [PaymentProblem.NOT_CHECKABLE] is
     * every other medium.
     *
     * [expectedSats] is what the reader knows was asked, from the payment request they sent. Never
     * [amountInSats]: the buyer writes that, and a smaller one would make a smaller invoice pass. It is
     * only compared: [PaymentProblem.RECEIPT_AMOUNT_DIFFERS], or [PaymentProblem.NO_AMOUNT].
     */
    fun proofProblems(
        proof: PaymentProofTag,
        expectedSats: Long,
    ): Set<PaymentProblem> {
        val problems = LinkedHashSet<PaymentProblem>()
        val claimed = amountInSats()
        if (claimed == null) {
            problems.add(PaymentProblem.NO_AMOUNT)
        } else if (claimed != expectedSats) {
            problems.add(PaymentProblem.RECEIPT_AMOUNT_DIFFERS)
        }
        problems.addAll(checkProof(proof, expectedSats))
        return problems
    }

    override fun collectProblems(collector: ProblemCollector) {
        collector.exactlyOne(OrderAmountTag.TAG_NAME) { OrderAmountTag.parse(it) != null }
        collector.atLeastOne(PaymentProofTag.TAG_NAME) { PaymentProofTag.parse(it)?.proof != null }
    }

    companion object {
        /** The same number as a NIP-25 external reaction. */
        const val KIND = 17

        const val SUBJECT = "order-receipt"

        fun build(
            merchant: PTag,
            orderId: String,
            amountInSats: Long,
            proofs: List<PaymentProofTag>,
            message: String = "",
            subject: String = SUBJECT,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<PaymentReceiptEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, message, createdAt) {
            require(proofs.isNotEmpty()) { "A receipt needs a proof" }

            envelope(merchant, subject, orderId)
            amount(amountInSats)
            paymentProofs(proofs)
            initializer()
        }
    }
}
