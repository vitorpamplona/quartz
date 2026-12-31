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
package com.vitorpamplona.quartz.nip99Classifieds.orders.tags

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.arrayOfNotNull
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["payment", <medium>, <reference>, <proof>]` on a receipt. What the two mean depends on the
 * medium: invoice and preimage, address and transaction id, mint and token, service and note,
 * provider reference and proof. [proof] is null when the sender left it out.
 */
@Stable
data class PaymentProofTag(
    val mediumCode: String,
    val reference: String,
    val proof: String?,
) {
    constructor(medium: PaymentMedium, reference: String, proof: String?) : this(medium.code, reference, proof)

    /** The medium; null when it is not one Quartz knows. [mediumCode] has it as written. */
    val medium: PaymentMedium? get() = PaymentMedium.of(mediumCode)

    /**
     * What makes two proofs the same payment: the medium and the proof (the reference, without one).
     * A payment counts once however many receipts, for however many orders, repeat it.
     */
    fun identity(): String = if (proof != null) "$mediumCode:proof:${proof.trim().normalized()}" else "$mediumCode:reference:${reference.trim().normalized()}"

    // A preimage and a txid are hex and an invoice bech32, in either case; a Cashu token is case-sensitive.
    private fun String.normalized() = if (medium == PaymentMedium.LIGHTNING || medium == PaymentMedium.BITCOIN) lowercase() else this

    fun toTagArray() = assemble(mediumCode, reference, proof)

    /** Without the proof, which may be spendable money. */
    override fun toString(): String = "PaymentProofTag($mediumCode, proof ${if (proof == null) "missing" else "hidden"})"

    companion object {
        const val TAG_NAME = "payment"

        fun isTag(tag: Array<String>) = parse(tag) != null

        fun parse(tag: Array<String>): PaymentProofTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotBlank()) { return null }
            val proof = tag.getOrNull(3)?.ifBlank { null }
            // A proof with a blank reference is still a proof (ecash with no mint named).
            ensure(tag[2].isNotBlank() || proof != null) { return null }
            return PaymentProofTag(tag[1], tag[2], proof)
        }

        fun assemble(
            mediumCode: String,
            reference: String,
            proof: String?,
        ) = arrayOfNotNull(TAG_NAME, mediumCode, reference, proof)
    }
}
