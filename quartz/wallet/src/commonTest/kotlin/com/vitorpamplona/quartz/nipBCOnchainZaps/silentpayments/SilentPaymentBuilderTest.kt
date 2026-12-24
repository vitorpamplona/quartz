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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.BitcoinTransaction
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtFinalizer
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSignatureVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSigner
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A silent payment from a NIP-BC wallet, the whole way: coin selection, the derived outputs, the
 * signer's ECDH share, signing, verifying and finalizing. The broadcast bytes must pay exactly the
 * keys BIP-352 derives from the inputs actually spent, at the fee and change a P2TR payment has.
 */
class SilentPaymentBuilderTest {
    private val senderPrivKey = "0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()
    private val senderPubKey = Secp256k1Instance.compressedPubKeyFor(senderPrivKey).copyOfRange(1, 33).toHexKey()
    private val senderScriptHex = TaprootAddress.scriptPubKeyHexForRecipient(senderPubKey)

    private val otherP2tr =
        TaprootAddress.scriptPubKeyForRecipient(
            Secp256k1Instance.compressedPubKeyFor("09".padStart(64, '0').hexToByteArray()).copyOfRange(1, 33).toHexKey(),
        )

    private val utxos =
        listOf(
            Utxo(txid = "11".repeat(32), vout = 0, valueSats = 60_000L, confirmations = 3),
            Utxo(txid = "22".repeat(32), vout = 1, valueSats = 25_000L, confirmations = 1),
            Utxo(txid = "33".repeat(32), vout = 4, valueSats = 9_000L, confirmations = 8),
        )

    private val first =
        SilentPaymentAddress.parse(
            Bip352Vectors.cases
                .first()
                .recipients
                .first()
                .address,
        )
    private val sameScan =
        Bip352Vectors.cases
            .flatMap { it.recipients }
            .map { SilentPaymentAddress.parse(it.address) }
            .first { it.scanKey.contentEquals(first.scanKey) && !it.spendKey.contentEquals(first.spendKey) }

    @Test
    fun paysTheKeysTheSpentInputsDerive() =
        runTest {
            listOf(
                listOf(first to 70_000L),
                listOf(first to 5_000L),
                listOf(first to 20_000L, sameScan to 30_000L, first to 1_000L),
            ).forEach { recipients ->
                var shares = 0
                val built =
                    SilentPaymentBuilder.build(senderPubKey, recipients, 3.0, utxos) { scanKey ->
                        shares++
                        SilentPayments.walletEcdhShare(senderPrivKey, scanKey)
                    }
                assertEquals(1, shares, "one ECDH share for one scan key")

                // The same payment to a P2TR placeholder picks the same coins, change and fee.
                val p2tr =
                    OnchainZapBuilder.buildToScripts(
                        senderPubKey,
                        recipients.map { otherP2tr to it.second },
                        3.0,
                        utxos,
                    )
                assertEquals(p2tr.selectedUtxos, built.selectedUtxos)
                assertEquals(p2tr.feeSats, built.feeSats)
                assertEquals(p2tr.changeSats, built.changeSats)

                val expected =
                    assertNotNull(
                        SilentPayments.outputKeys(
                            recipients.map { it.first },
                            built.selectedUtxos.map {
                                SilentPayments.Input(it.txid, it.vout.toLong(), TaprootAddress.tweakSecretKey(senderPrivKey), isTaproot = true)
                            },
                        ),
                    )

                assertEquals(built.selectedUtxos.size, PsbtSigner.signKeyPathInputs(built.psbt, senderPrivKey))
                assertTrue(PsbtSignatureVerifier.verifyAllKeyPathInputs(built.psbt))
                val tx = BitcoinTransaction.parse(PsbtFinalizer.finalize(built.psbt).serialize())

                recipients.forEachIndexed { i, (_, sats) ->
                    assertEquals(TaprootAddress.outputKeyToScriptPubKey(expected[i]).toHexKey(), tx.outputs[i].scriptPubKey.toHexKey())
                    assertEquals(sats, tx.outputs[i].valueSats)
                }
                if (built.changeSats > 0) {
                    assertEquals(recipients.size + 1, tx.outputs.size)
                    assertEquals(
                        senderScriptHex,
                        tx.outputs
                            .last()
                            .scriptPubKey
                            .toHexKey(),
                    )
                    assertEquals(built.changeSats, tx.outputs.last().valueSats)
                } else {
                    assertEquals(recipients.size, tx.outputs.size)
                }
                assertEquals(built.selectedUtxos.sumOf { it.valueSats }, tx.outputs.sumOf { it.valueSats } + built.feeSats)
            }
        }

    @Test
    fun aLocalKeySignerGivesTheSharesAndAReadOnlyOneRefuses() =
        runTest {
            val signer = NostrSignerInternal(KeyPair(senderPrivKey))
            assertTrue(signer.supportsSilentPaymentShare())
            assertEquals(
                SilentPayments.walletEcdhShare(senderPrivKey, first.scanKey).toHexKey(),
                signer.silentPaymentShare(first.scanKey).toHexKey(),
            )
            val built = SilentPaymentBuilder.build(senderPubKey, listOf(first to 10_000L), 2.0, utxos, ecdhShare = { signer.silentPaymentShare(it) })
            assertEquals(10_000L, built.recipientSats)

            val readOnly = NostrSignerInternal(KeyPair(pubKey = senderPubKey.hexToByteArray()))
            assertFalse(readOnly.supportsSilentPaymentShare())
            assertFailsWith<SignerExceptions.ReadOnlyException> { readOnly.silentPaymentShare(first.scanKey) }
        }
}
