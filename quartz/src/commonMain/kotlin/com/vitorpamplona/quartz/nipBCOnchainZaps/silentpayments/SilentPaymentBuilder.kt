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
package com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress

/**
 * Builds the unsigned PSBT that pays [SilentPaymentAddress] recipients from a NIP-BC wallet.
 *
 * A silent payment's output depends on which inputs the payment spends, so coin selection runs
 * first with a placeholder P2TR output of the same size (a silent payment output is P2TR), then
 * the real outputs are derived from the chosen inputs and swapped in. Amounts, change and fee are
 * exactly those of [OnchainZapBuilder.buildToScripts] for a P2TR recipient.
 */
object SilentPaymentBuilder {
    // Stands in for the real output during coin selection only; same size as any P2TR output.
    private val placeholderScript = byteArrayOf(0x51, 0x20) + ByteArray(31) + byteArrayOf(0x01)

    /**
     * @param senderPubKey The wallet's x-only Nostr pubkey (hex).
     * @param recipients Each silent payment address and the amount it receives.
     * @param ecdhShare The wallet key's ECDH share with a scan key ([SilentPayments.walletEcdhShare]),
     *        usually `NostrSigner.silentPaymentEcdhShare`, which keeps the key in the signer.
     * @throws com.vitorpamplona.quartz.nipBCOnchainZaps.builder.InsufficientFundsException as
     *         [OnchainZapBuilder.buildToScripts] does.
     * @throws IllegalArgumentException for the same reasons, or when a scan key is paid more than
     *         [SilentPayments.K_MAX] times.
     */
    suspend fun build(
        senderPubKey: HexKey,
        recipients: List<Pair<SilentPaymentAddress, Long>>,
        feeRateSatPerVByte: Double,
        availableUtxos: List<Utxo>,
        allowUnconfirmed: Boolean = false,
        ecdhShare: suspend (scanKey: ByteArray) -> ByteArray,
    ): OnchainZapBuilder.Result {
        require(recipients.isNotEmpty()) { "must have at least one recipient" }
        val draft =
            OnchainZapBuilder.buildToScripts(
                senderPubKey = senderPubKey,
                recipients = recipients.map { (_, sats) -> placeholderScript to sats },
                feeRateSatPerVByte = feeRateSatPerVByte,
                availableUtxos = availableUtxos,
                allowUnconfirmed = allowUnconfirmed,
            )

        val outputKeys =
            SilentPayments.outputKeysForWallet(
                recipients = recipients.map { it.first },
                outpoints = draft.selectedUtxos.map { it.txid to it.vout.toLong() },
                walletOutputKey = TaprootAddress.tweakOutputKey(senderPubKey.hexToByteArray()),
                ecdhShare = ecdhShare,
            )
        checkNotNull(outputKeys) { "the inputs' keys sum to zero" }

        return OnchainZapBuilder.withRecipientScripts(draft, senderPubKey, outputKeys.map { TaprootAddress.outputKeyToScriptPubKey(it) })
    }
}
