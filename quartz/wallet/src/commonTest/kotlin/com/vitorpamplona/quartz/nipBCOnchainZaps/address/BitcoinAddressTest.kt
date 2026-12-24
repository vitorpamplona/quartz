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
package com.vitorpamplona.quartz.nipBCOnchainZaps.address

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BitcoinAddressTest {
    private fun assertScript(
        address: String,
        type: BitcoinAddressType,
        scriptHex: String,
    ) {
        val parsed = BitcoinAddress.parse(address)
        assertEquals(type, parsed.type, address)
        assertEquals(scriptHex, parsed.scriptPubKey.toHexKey(), address)
    }

    @Test
    fun parsesLegacyP2pkh() {
        // The genesis block's coinbase address.
        assertScript(
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
            BitcoinAddressType.P2PKH,
            "76a91462e907b15cbf27d5425399ebf6f0fb50ebb88f1888ac",
        )
    }

    @Test
    fun parsesP2sh() {
        assertScript(
            "3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy",
            BitcoinAddressType.P2SH,
            "a914b472a266d0bd89c13706a4132ccfb16f7c3b9fcb87",
        )
    }

    @Test
    fun parsesNativeSegwitV0() {
        // BIP-173 vectors.
        assertScript(
            "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4",
            BitcoinAddressType.P2WPKH,
            "0014751e76e8199196d454941c45d1b3a323f1433bd6",
        )
        assertScript(
            "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3",
            BitcoinAddressType.P2WSH,
            "00201863143c14c5166804bd19203356da136c985678cd4d27a1b8c6329604903262",
        )
    }

    @Test
    fun parsesTaprootAndMatchesTheNipBcDerivation() {
        val pubKey = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
        val address = TaprootAddress.fromPubKey(pubKey)
        val parsed = BitcoinAddress.parse(address)
        assertEquals(BitcoinAddressType.P2TR, parsed.type)
        assertEquals(TaprootAddress.scriptPubKeyHexForRecipient(pubKey), parsed.scriptPubKey.toHexKey())
    }

    @Test
    fun acceptsAnUppercaseBech32AddressAndNormalizesIt() {
        val parsed = BitcoinAddress.parse("  BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4\n")
        assertEquals("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", parsed.address)
    }

    @Test
    fun refusesWhatAMainnetWalletMustNotPay() {
        listOf(
            // mixed case (BIP-173)
            "bc1qW508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4",
            // testnet bech32 and Base58
            "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx",
            "mipcBbFg9gMiCh81Kj8tqqdgoZub1ZJRfn",
            // witness v16: valid bech32m, not yet a standard output
            "bc1sw50qgdz25j",
            // bad checksums
            "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5",
            "175tWpb8K1S7NmH4Zx6rewF9WQrcZv245W",
            // not an address
            "",
            "npub1sg6plzptd64u62a878hep2kev88swjh3tw00gjsfl8f237lmu63q0uf63m",
            "lnbc1",
        ).forEach {
            assertNull(BitcoinAddress.parseOrNull(it), it)
            assertFalse(BitcoinAddress.isPayableMainnetAddress(it), it)
        }
    }

    @Test
    fun dustThresholdsMatchBitcoinCore() {
        assertEquals(546L, BitcoinAddress.parse("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa").dustThresholdSats)
        assertEquals(540L, BitcoinAddress.parse("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy").dustThresholdSats)
        assertEquals(294L, BitcoinAddress.parse("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4").dustThresholdSats)
        assertEquals(
            330L,
            BitcoinAddress.parse("bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3").dustThresholdSats,
        )
        assertEquals(
            330L,
            BitcoinAddress.dustThresholdFor(TaprootAddress.scriptPubKeyForRecipient("79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798")),
        )
    }

    @Test
    fun equalityFollowsTheNormalizedAddress() {
        assertTrue(
            BitcoinAddress.parse("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4") ==
                BitcoinAddress.parse("BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4"),
        )
    }
}
