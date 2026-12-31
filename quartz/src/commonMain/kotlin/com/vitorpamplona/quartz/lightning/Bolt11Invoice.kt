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
package com.vitorpamplona.quartz.lightning

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** The chain a BOLT11 invoice is paid on, by the prefix after `ln`. */
enum class Bolt11Network(
    val prefix: String,
) {
    BITCOIN("bc"),
    TESTNET("tb"),
    SIGNET("tbs"),
    REGTEST("bcrt"),
}

/**
 * What a payer has to know about a BOLT11 invoice before paying it, from [LnInvoiceUtil.parseInvoice].
 * Its checksum was verified; its signature was not.
 */
@Immutable
class Bolt11Invoice(
    val network: Bolt11Network,
    /** Null when the invoice leaves the amount to the payer. */
    val amountMsat: Long?,
    /** SHA-256 of the preimage the payer gets for paying. */
    val paymentHash: HexKey,
    val timestamp: Long,
    val description: String?,
    val expirySeconds: Long?,
) {
    /** When it stops being payable, in Unix seconds: BOLT11 gives an invoice that does not say an hour. */
    fun expiresAt(): Long = timestamp + (expirySeconds ?: LnInvoiceUtil.DEFAULT_EXPIRY_SECONDS)
}
