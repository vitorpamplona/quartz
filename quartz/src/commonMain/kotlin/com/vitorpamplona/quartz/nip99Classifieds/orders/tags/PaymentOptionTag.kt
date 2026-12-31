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
import com.vitorpamplona.quartz.lightning.Bolt11Invoice
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip99Classifieds.orders.stripLightningScheme
import com.vitorpamplona.quartz.utils.ensure

/**
 * `["payment", <medium>, <request>]` on a payment request: one way to pay. [request] is an invoice
 * or a Lightning address, a Bitcoin address, a Cashu payment request, whatever the medium takes.
 */
@Stable
class PaymentOptionTag(
    val mediumCode: String,
    val request: String,
) {
    constructor(medium: PaymentMedium, request: String) : this(medium.code, request)

    /** The medium; null when it is not one Quartz knows. [mediumCode] has it as written. */
    val medium: PaymentMedium? get() = PaymentMedium.of(mediumCode)

    /**
     * The BOLT11 invoice of a Lightning option, as text and unchecked; null for a Lightning address,
     * a BOLT12 offer and other media.
     */
    fun bolt11(): String? = lightning()?.takeIf { it.startsWith("ln", ignoreCase = true) && !it.contains('@') && !isBolt12(it) && !it.startsWith("lnurl", ignoreCase = true) }

    /** [bolt11] decoded; null when there is none or it does not decode. */
    fun invoice(): Bolt11Invoice? = bolt11()?.let(LnInvoiceUtil::parseInvoice)

    /** The Lightning address (LUD-16) of a Lightning option. A destination: its invoice has to be asked for. */
    fun lightningAddress(): String? = lightning()?.takeIf(::isLightningAddress)

    /** The BOLT12 offer of a Lightning option. */
    fun bolt12Offer(): String? = lightning()?.takeIf(::isBolt12)

    /** Whether a Lightning option is an LNURL, which only a wallet that speaks it can resolve. */
    internal fun isLnurl(): Boolean = lightning()?.startsWith("lnurl1", ignoreCase = true) == true

    private fun lightning(): String? = if (medium == PaymentMedium.LIGHTNING) stripLightningScheme(request) else null

    private fun isBolt12(value: String) = value.startsWith("lno1", ignoreCase = true)

    fun toTagArray() = assemble(mediumCode, request)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is PaymentOptionTag &&
                    mediumCode == other.mediumCode &&
                    request == other.request
            )

    override fun hashCode(): Int {
        var result = mediumCode.hashCode()
        result = 31 * result + request.hashCode()
        return result
    }

    override fun toString(): String = "PaymentOptionTag($mediumCode, $request)"

    companion object {
        const val TAG_NAME = "payment"

        /** A user of 64 characters, a domain of 253 and a port: nothing longer is an address. */
        private const val MAX_LIGHTNING_ADDRESS_LENGTH = 64 + 1 + 253 + 6

        /** `user@domain` or `user@domain:port`. By hand: a regex with a repeated group recurses once a label. */
        private fun isLightningAddress(value: String): Boolean {
            if (value.length > MAX_LIGHTNING_ADDRESS_LENGTH) return false
            val at = value.indexOf('@')
            if (at <= 0 || !(0 until at).all { value[it].isAsciiLetterOrDigit() || value[it] in "._+-" }) return false
            val host = value.substring(at + 1)
            val port = host.substringAfter(':', "0")
            if (port.length !in 1..5 || !port.all { it in '0'..'9' }) return false
            return host.substringBefore(':').split('.').all { label -> label.isNotEmpty() && label.all { it.isAsciiLetterOrDigit() || it == '-' } }
        }

        private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

        fun isTag(tag: Array<String>) = parse(tag) != null

        fun parse(tag: Array<String>): PaymentOptionTag? {
            ensure(tag.has(2)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotBlank()) { return null }
            ensure(tag[2].isNotBlank()) { return null }
            return PaymentOptionTag(tag[1], tag[2])
        }

        fun assemble(
            mediumCode: String,
            request: String,
        ) = arrayOf(TAG_NAME, mediumCode, request)
    }
}
