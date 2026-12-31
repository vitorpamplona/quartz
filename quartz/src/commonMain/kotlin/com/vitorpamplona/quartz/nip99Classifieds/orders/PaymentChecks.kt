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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.lightning.Bolt11Invoice
import com.vitorpamplona.quartz.lightning.Bolt11Network
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArrayOrNull
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag

/** Why a payment option must not be paid, or why a proof does not prove a payment. */
enum class PaymentProblem {
    /** The invoice does not decode, or its checksum is wrong. */
    INVALID_INVOICE,

    /** The invoice is for a test network. */
    WRONG_NETWORK,

    /** The invoice names an amount other than the one asked for, to the millisatoshi. */
    AMOUNT_DIFFERS,

    /** The request or the invoice, whichever ends first, has ended. */
    EXPIRED,

    /** The message has no readable amount to compare with. */
    NO_AMOUNT,

    /** The proof is missing. */
    NO_PROOF,

    /** The preimage does not hash to the invoice's payment hash. */
    PREIMAGE_DIFFERS,

    /** Only the medium itself can check this proof: a block explorer, the mint, the provider. */
    NOT_CHECKABLE,
}

/**
 * Checks a BOLT11 [invoice] before paying it for [amountInSats]: it decodes, is for Bitcoin
 * mainnet, is still payable at [now] (and before [requestExpiration]), and asks for exactly that
 * amount. An invoice with no amount passes, and the payer has to give the wallet [amountInSats]
 * itself ([Bolt11Invoice.amountMsat] is null). Run it on the invoice a Lightning address returns too.
 */
fun checkInvoice(
    invoice: String,
    amountInSats: Long?,
    now: Long,
    requestExpiration: Long? = null,
): Set<PaymentProblem> {
    val problems = LinkedHashSet<PaymentProblem>()
    if (requestExpiration != null && requestExpiration <= now) problems.add(PaymentProblem.EXPIRED)
    val parsed = LnInvoiceUtil.parseInvoice(invoice)
    if (parsed == null) {
        problems.add(PaymentProblem.INVALID_INVOICE)
        return problems
    }
    if (parsed.expiresAt() <= now) problems.add(PaymentProblem.EXPIRED)
    problems.addAmountAndNetworkOf(parsed, amountInSats)
    return problems
}

private fun MutableSet<PaymentProblem>.addAmountAndNetworkOf(
    invoice: Bolt11Invoice,
    amountInSats: Long?,
) {
    if (invoice.network != Bolt11Network.BITCOIN) add(PaymentProblem.WRONG_NETWORK)
    if (amountInSats == null) {
        add(PaymentProblem.NO_AMOUNT)
    } else if (invoice.amountMsat != null && invoice.amountMsat != amountInSats * MSATS_PER_SAT) {
        add(PaymentProblem.AMOUNT_DIFFERS)
    }
}

/** See [PaymentReceiptEvent.proofProblems]. */
internal fun checkProof(
    proof: PaymentProofTag,
    amountInSats: Long?,
): Set<PaymentProblem> {
    if (proof.proof == null) return setOf(PaymentProblem.NO_PROOF)
    if (proof.medium != PaymentMedium.LIGHTNING) return setOf(PaymentProblem.NOT_CHECKABLE)
    val invoice = LnInvoiceUtil.parseInvoice(stripLightningScheme(proof.reference)) ?: return setOf(PaymentProblem.INVALID_INVOICE)
    val problems = LinkedHashSet<PaymentProblem>()
    problems.addAmountAndNetworkOf(invoice, amountInSats)
    if (!isPreimageOf(proof.proof, invoice.paymentHash)) problems.add(PaymentProblem.PREIMAGE_DIFFERS)
    return problems
}

/** Whether [preimage], 32 bytes in hex, is the secret behind [paymentHash]: its SHA-256 is that hash. */
fun isPreimageOf(
    preimage: String,
    paymentHash: HexKey,
): Boolean {
    val bytes = preimage.trim().takeIf { it.length == PREIMAGE_HEX_LENGTH }?.hexToByteArrayOrNull() ?: return false
    return sha256(bytes).toHexKey() == paymentHash.lowercase()
}

internal const val MSATS_PER_SAT = 1000L
private const val PREIMAGE_HEX_LENGTH = 64

/** An invoice or a Lightning address without the `lightning:` some clients put before it. */
internal fun stripLightningScheme(value: String): String = value.trim().let { if (it.startsWith("lightning:", ignoreCase = true)) it.substring(10) else it }
