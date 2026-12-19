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
package com.vitorpamplona.quartz.nipBCOnchainZaps.builder

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddressVectors
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.BitcoinTransaction
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtFinalizer
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSignatureVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSigner
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pays every address in [BitcoinAddressVectors] the whole way a withdrawal goes: coin
 * selection, signing, signature verification, finalizing and serializing, then reads the raw
 * transaction back. Whatever a user pastes, the bytes broadcast must pay that address's script
 * the amount asked, return the change to the wallet, and carry at least the fee rate chosen.
 */
class PayEveryAddressTypeTest {
    private val senderPrivKey = "0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()
    private val senderPubKey = Secp256k1Instance.compressedPubKeyFor(senderPrivKey).copyOfRange(1, 33).toHexKey()
    private val senderScriptHex = TaprootAddress.scriptPubKeyHexForRecipient(senderPubKey)

    private val utxos =
        listOf(
            Utxo(txid = "11".repeat(32), vout = 0, valueSats = 60_000L, confirmations = 3),
            Utxo(txid = "22".repeat(32), vout = 1, valueSats = 25_000L, confirmations = 1),
        )

    private fun signedTransaction(
        address: String,
        amountSats: Long,
        feeRate: Double,
    ): Pair<OnchainZapBuilder.Result, BitcoinTransaction> {
        val built =
            OnchainZapBuilder.buildToScripts(
                senderPubKey = senderPubKey,
                recipients = listOf(BitcoinAddress.scriptPubKeyFor(address) to amountSats),
                feeRateSatPerVByte = feeRate,
                availableUtxos = utxos,
            )
        assertEquals(built.selectedUtxos.size, PsbtSigner.signKeyPathInputs(built.psbt, senderPrivKey), address)
        assertTrue(PsbtSignatureVerifier.verifyAllKeyPathInputs(built.psbt), address)
        val raw = PsbtFinalizer.finalize(built.psbt).serialize()
        return built to BitcoinTransaction.parse(raw)
    }

    @Test
    fun paysEveryAddressTypeWithChange() {
        BitcoinAddressVectors.valid.forEach { v ->
            val (built, tx) = signedTransaction(v.address, amountSats = 70_000L, feeRate = 3.0)

            assertEquals(2, tx.outputs.size, v.address)
            assertEquals(v.scriptPubKeyHex, tx.outputs[0].scriptPubKey.toHexKey(), v.address)
            assertEquals(70_000L, tx.outputs[0].valueSats, v.address)
            assertEquals(senderScriptHex, tx.outputs[1].scriptPubKey.toHexKey(), v.address)

            val spent = built.selectedUtxos.sumOf { it.valueSats }
            assertEquals(spent, tx.outputs.sumOf { it.valueSats } + built.feeSats, v.address)
            assertTrue(tx.inputs.all { it.witness.size == 1 && it.witness[0].size == 64 }, v.address)
            assertFeeRateAtLeast(tx, built.feeSats, 3.0, v.address)
        }
    }

    @Test
    fun paysEveryAddressTypeItsDustMinimumAndTheWholeBalance() {
        BitcoinAddressVectors.valid.forEach { v ->
            val dust = BitcoinAddress.parse(v.address).dustThresholdSats
            val (_, smallest) = signedTransaction(v.address, dust, feeRate = 1.0)
            assertEquals(dust, smallest.outputs[0].valueSats, v.address)

            // "Max": everything confirmed, fee taken out, no change output left behind.
            val max = OnchainZapBuilder.maxSpendableSats(utxos, 12.0)
            val (built, all) = signedTransaction(v.address, max, feeRate = 12.0)
            assertEquals(1, all.outputs.size, v.address)
            assertEquals(max, all.outputs[0].valueSats, v.address)
            assertEquals(utxos.sumOf { it.valueSats }, max + built.feeSats, v.address)
            assertFeeRateAtLeast(all, built.feeSats, 12.0, v.address)
        }
    }

    /** The builder estimates size for P2TR outputs; every other type is smaller, so it may only overpay. */
    private fun assertFeeRateAtLeast(
        tx: BitcoinTransaction,
        feeSats: Long,
        feeRate: Double,
        label: String,
    ) {
        val stripped = tx.serializeForId().size
        val total = tx.serialize().size
        val vsize = ceil((stripped * 3 + total) / 4.0)
        assertTrue(feeSats >= ceil(vsize * feeRate).toLong(), "$label pays $feeSats sats for $vsize vB at $feeRate sat/vB")
    }
}
