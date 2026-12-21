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
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The sending half of BIP-352's official test vectors ([Bip352Vectors]): for every case, the
 * outputs [SilentPayments.outputKeys] derives must be one of the sets the BIP accepts, and a
 * payment the BIP refuses must be refused.
 */
class SilentPaymentVectorsTest {
    @Test
    fun everyVectorDerivesAnAcceptedOutputSet() {
        var checked = 0
        Bip352Vectors.cases.forEach { case ->
            val recipients =
                case.recipients.flatMap { r ->
                    val address = SilentPaymentAddress.parse(r.address)
                    assertEquals(r.scanKey, address.scanKey.toHexKey(), case.comment)
                    assertEquals(r.spendKey, address.spendKey.toHexKey(), case.comment)
                    List(r.count) { address }
                }
            val inputs =
                case.inputs
                    .filter { it.eligible }
                    .map { SilentPayments.Input(it.txid, it.vout, it.privateKey.hexToByteArray(), it.isTaproot) }

            // The smallest outpoint is taken over every input, counted or not.
            val outpoints = case.inputs.map { it.txid to it.vout }

            if (inputs.isEmpty()) {
                assertTrue(case.outputSets.isEmpty(), "${case.comment}: no eligible input, yet outputs are expected")
                return@forEach
            }

            val sum = SilentPayments.sumPrivateKeys(inputs.map { SilentPayments.inputPrivateKey(it) })
            assertEquals(case.privateKeySum, sum?.toHexKey(), case.comment)

            if (case.outputSets.isEmpty()) {
                // Refused: the keys sum to zero, or one scan key is paid more than K_MAX times.
                val outputs =
                    try {
                        SilentPayments.outputKeys(recipients, inputs, outpoints)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                assertNull(outputs, "${case.comment}: the BIP refuses this payment")
            } else {
                val outputs = assertNotNull(SilentPayments.outputKeys(recipients, inputs, outpoints), case.comment)
                val derived = outputs.map { it.toHexKey() }.toSet()
                assertEquals(outputs.size, derived.size, "${case.comment}: duplicate outputs")
                assertTrue(
                    case.outputSets.any { it.toSet() == derived },
                    "${case.comment}: $derived is none of ${case.outputSets}",
                )
            }
            checked++
        }
        assertTrue(checked >= 20, "only $checked vectors checked")
    }

    /**
     * The path a wallet signer takes, which never hands out its key ([SilentPayments.outputKeysForWallet]
     * with [SilentPayments.walletEcdhShare]), must derive what the plain sender math derives from
     * the tweaked key itself, for keys of both parities and any number of inputs.
     */
    @Test
    fun theWalletPathMatchesThePlainSenderMath() =
        runTest {
            val recipients =
                Bip352Vectors.cases
                    .flatMap { it.recipients }
                    .map { SilentPaymentAddress.parse(it.address) }
                    .distinct()
                    .take(6)
            assertTrue(recipients.map { it.scanKey.toHexKey() }.distinct().size < recipients.size, "want a shared scan key")

            val parities = mutableSetOf<Int>()
            (1..12).forEach { i ->
                val internal = testKey(i)
                val senderXOnly = Secp256k1Instance.compressedPubKeyFor(internal).copyOfRange(1, 33)
                val outputKey = TaprootAddress.tweakOutputKey(senderXOnly)
                parities += Secp256k1Instance.compressedPubKeyFor(TaprootAddress.tweakSecretKey(internal))[0].toInt()

                val outpoints = (0 until (i % 4) + 1).map { n -> (n + i).toString(16).padStart(2, '0').repeat(32) to n.toLong() * 3 }
                val tweakedKey = TaprootAddress.tweakSecretKey(internal)
                val plain = SilentPayments.outputKeys(recipients, outpoints.map { (txid, vout) -> SilentPayments.Input(txid, vout, tweakedKey, isTaproot = true) })
                val shares = mutableListOf<String>()
                val wallet =
                    SilentPayments.outputKeysForWallet(recipients, outpoints, outputKey) { scanKey ->
                        shares += scanKey.toHexKey()
                        SilentPayments.walletEcdhShare(internal, scanKey)
                    }

                assertNotNull(plain)
                assertNotNull(wallet)
                assertEquals(plain.map { it.toHexKey() }, wallet.map { it.toHexKey() }, "key $i")
                assertEquals(shares.distinct(), shares, "one share per scan key")
            }
            assertEquals(setOf(0x02, 0x03), parities, "both parities of the tweaked key are covered")
        }

    @Test
    fun aRecipientsOutputsCountUpWithinItsScanKey() {
        val address =
            SilentPaymentAddress.parse(
                Bip352Vectors.cases
                    .first()
                    .recipients
                    .first()
                    .address,
            )
        val input = SilentPayments.Input("11".repeat(32), 0, testKey(1), isTaproot = false)
        val two = assertNotNull(SilentPayments.outputKeys(listOf(address, address), listOf(input)))
        val one = assertNotNull(SilentPayments.outputKeys(listOf(address), listOf(input)))
        assertContentEquals(one[0], two[0])
        assertTrue(!one[0].contentEquals(two[1]), "k = 1 derives a different output")
    }

    @Test
    fun aPaymentNeedsAnInput() {
        val address =
            SilentPaymentAddress.parse(
                Bip352Vectors.cases
                    .first()
                    .recipients
                    .first()
                    .address,
            )
        assertFailsWith<IllegalArgumentException> { SilentPayments.outputKeys(listOf(address), emptyList()) }
    }

    private fun testKey(i: Int): ByteArray {
        val key = ByteArray(32)
        key[31] = i.toByte()
        key[0] = (i * 37).toByte()
        if (!Secp256k1Instance.isPrivateKeyValid(key)) fail("test key $i")
        return key
    }
}
