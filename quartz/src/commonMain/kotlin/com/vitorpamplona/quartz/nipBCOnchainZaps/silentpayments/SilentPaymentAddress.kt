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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.utils.secp256k1.secp256k1Backend

/**
 * A BIP-352 silent payment address, `sp1q…`: a scan key and a spend key from which every payer
 * derives a fresh Taproot output only the receiver can find, so the address can be published
 * (a profile's `bitcoin:?sp=` payment target) without linking the payments made to it.
 *
 * Only mainnet (`sp`) addresses are accepted, as for [com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddress].
 * Versions 1 to 30 are read as version 0, their extra data ignored, as BIP-352 asks of a v0 payer;
 * version 31 is refused.
 *
 * @property address The address, lowercased.
 * @property version The address version (0 today).
 * @property scanKey `B_scan`, a 33-byte compressed point.
 * @property spendKey `B_m`, a 33-byte compressed point (the spend key, tweaked by a label if any).
 */
@Immutable
class SilentPaymentAddress private constructor(
    val address: String,
    val version: Int,
    val scanKey: ByteArray,
    val spendKey: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is SilentPaymentAddress && other.address == address

    override fun hashCode(): Int = address.hashCode()

    override fun toString(): String = address

    companion object {
        const val HRP_MAINNET = "sp"
        const val HRP_TESTNET = "tsp"

        /** BIP-352's limit on the encoded length, past bech32's usual 90 characters. */
        const val MAX_LENGTH = 1023

        private const val KEY_SIZE = 33
        private const val PAYLOAD_SIZE = 2 * KEY_SIZE

        /**
         * Parse [input], ignoring surrounding whitespace.
         *
         * @throws IllegalArgumentException with the reason when it is not a mainnet silent payment
         *         address: wrong prefix or checksum, mixed case, version 31, a short payload or a
         *         key that is not a point on the curve.
         */
        fun parse(input: String): SilentPaymentAddress {
            val trimmed = input.trim()
            require(trimmed.length <= MAX_LENGTH) { "silent payment address too long" }
            val lower = trimmed.lowercase()
            require(trimmed == lower || trimmed == trimmed.uppercase()) { "mixed-case silent payment address" }
            require(lower.startsWith(HRP_MAINNET + "1")) {
                if (lower.startsWith(HRP_TESTNET + "1")) "not a mainnet silent payment address" else "not a silent payment address"
            }

            val (hrp, data, encoding) =
                try {
                    Bech32.decode(lower)
                } catch (e: IllegalArgumentException) {
                    throw e
                } catch (e: Exception) {
                    throw IllegalArgumentException("not a silent payment address", e)
                }
            require(hrp == HRP_MAINNET) { "not a mainnet silent payment address" }
            require(encoding == Bech32.Encoding.Bech32m) { "silent payment addresses use bech32m" }
            require(data.isNotEmpty()) { "empty silent payment address" }

            val version = data[0].toInt()
            require(version != 31) { "unsupported silent payment address version 31" }

            val payload = Bech32.five2eight(data, 1)
            if (version == 0) {
                require(payload.size == PAYLOAD_SIZE) { "a version 0 address carries exactly two keys" }
            } else {
                require(payload.size >= PAYLOAD_SIZE) { "silent payment address too short" }
            }

            val scanKey = payload.copyOfRange(0, KEY_SIZE)
            val spendKey = payload.copyOfRange(KEY_SIZE, PAYLOAD_SIZE)
            require(isPoint(scanKey) && isPoint(spendKey)) { "silent payment key is not a valid point" }

            return SilentPaymentAddress(lower, version, scanKey, spendKey)
        }

        /** [parse], or null when [input] is not a mainnet silent payment address. */
        fun parseOrNull(input: String): SilentPaymentAddress? =
            try {
                parse(input)
            } catch (_: IllegalArgumentException) {
                null
            }

        /** The version 0 mainnet address of [scanKey] and [spendKey], both 33-byte compressed points. */
        fun encode(
            scanKey: ByteArray,
            spendKey: ByteArray,
        ): String {
            require(scanKey.size == KEY_SIZE && spendKey.size == KEY_SIZE) { "keys must be 33-byte compressed points" }
            val data = ArrayList<Byte>(1 + (PAYLOAD_SIZE * 8 + 4) / 5)
            data.add(0)
            data.addAll(Bech32.eight2five(scanKey + spendKey))
            return Bech32.encode(HRP_MAINNET, data, Bech32.Encoding.Bech32m)
        }

        private fun isPoint(key: ByteArray): Boolean {
            if (key.size != KEY_SIZE || (key[0].toInt() != 0x02 && key[0].toInt() != 0x03)) return false
            // Negation parses the point, which libsecp256k1 refuses when it is off the curve.
            return try {
                secp256k1Backend.pubKeyNegate(key)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
