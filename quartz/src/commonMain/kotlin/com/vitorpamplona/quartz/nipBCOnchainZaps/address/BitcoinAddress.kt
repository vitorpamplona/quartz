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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.SegwitAddress

/** The output script a Bitcoin address pays to. */
enum class BitcoinAddressType {
    /** Legacy pay-to-pubkey-hash, `1…`. */
    P2PKH,

    /** Pay-to-script-hash, `3…` (often a wrapped segwit wallet). */
    P2SH,

    /** Native segwit v0 pay-to-witness-pubkey-hash, `bc1q…` (20-byte program). */
    P2WPKH,

    /** Native segwit v0 pay-to-witness-script-hash, `bc1q…` (32-byte program). */
    P2WSH,

    /** Taproot, `bc1p…`: the type of every NIP-BC wallet. */
    P2TR,
}

/**
 * A mainnet Bitcoin address a wallet can pay: legacy Base58Check (`1…`, `3…`)
 * or native segwit (`bc1q…`, `bc1p…`).
 *
 * Only the five standard output types are accepted. Testnet and signet
 * addresses are refused, since paying one from a mainnet wallet is always a
 * mistake, and so are future witness versions (v2+) and v1 programs that are
 * not 32 bytes, which today anyone could spend.
 *
 * @property address The address, normalized (bech32 lowercased).
 * @property type The output type it pays.
 * @property scriptPubKey The output script a transaction pays to.
 */
@Immutable
class BitcoinAddress private constructor(
    val address: String,
    val type: BitcoinAddressType,
    val scriptPubKey: ByteArray,
) {
    /** Smallest amount an output to this address may carry and still relay: see [dustThresholdFor]. */
    val dustThresholdSats: Long get() = dustThresholdFor(scriptPubKey)

    override fun equals(other: Any?): Boolean = other is BitcoinAddress && other.address == address

    override fun hashCode(): Int = address.hashCode()

    override fun toString(): String = address

    companion object {
        private const val P2PKH_VERSION: Byte = 0x00
        private const val P2SH_VERSION: Byte = 0x05

        private const val OP_DUP: Byte = 0x76
        private const val OP_HASH160: Byte = 0xA9.toByte()
        private const val OP_EQUALVERIFY: Byte = 0x88.toByte()
        private const val OP_CHECKSIG: Byte = 0xAC.toByte()
        private const val OP_EQUAL: Byte = 0x87.toByte()
        private const val PUSH_20: Byte = 0x14

        /**
         * Parse [input] as a payable mainnet address, ignoring surrounding
         * whitespace.
         *
         * @throws IllegalArgumentException with the reason when it is not one.
         */
        fun parse(input: String): BitcoinAddress {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "empty address" }

            val lower = trimmed.lowercase()
            if (lower.startsWith("bc1") || lower.startsWith("tb1") || lower.startsWith("bcrt1")) {
                return parseSegwit(trimmed, lower)
            }
            return parseBase58(trimmed)
        }

        /** [parse], or null when [input] is not a payable mainnet address. */
        fun parseOrNull(input: String): BitcoinAddress? =
            try {
                parse(input)
            } catch (_: IllegalArgumentException) {
                null
            }

        /** True when [input] is a mainnet address [parse] accepts. */
        fun isPayableMainnetAddress(input: String): Boolean = parseOrNull(input) != null

        /** The output script [address] pays to. @throws IllegalArgumentException when it is not payable. */
        fun scriptPubKeyFor(address: String): ByteArray = parse(address).scriptPubKey

        /**
         * Bitcoin Core's default dust limit for an output carrying [scriptPubKey]
         * (`GetDustThreshold` at the 3 sat/vB dust relay fee): the cost of
         * creating the output plus the cost of later spending it. 546 sats for
         * P2PKH, 540 for P2SH, 294 for P2WPKH, 330 for P2WSH and P2TR. An output
         * below it is non-standard and nodes will not relay the transaction.
         */
        fun dustThresholdFor(scriptPubKey: ByteArray): Long {
            val len = scriptPubKey.size
            val outputSize = 8 + compactSizeLength(len) + len
            // Spending a witness output costs 32+4+1+(107/4)+4 vbytes; a legacy one 32+4+1+107+4.
            val spendSize = if (isWitnessProgram(scriptPubKey)) 67 else 148
            return (outputSize + spendSize) * 3L
        }

        private fun parseSegwit(
            original: String,
            lower: String,
        ): BitcoinAddress {
            // BIP-173: an address is all lowercase or all uppercase, never mixed.
            require(original == lower || original == original.uppercase()) { "mixed-case bech32 address" }

            val decoded = SegwitAddress.decode(lower)
            require(decoded.hrp == SegwitAddress.HRP_MAINNET) { "not a mainnet address" }

            val type =
                when {
                    decoded.witnessVersion == 0 && decoded.program.size == 20 -> BitcoinAddressType.P2WPKH
                    decoded.witnessVersion == 0 && decoded.program.size == 32 -> BitcoinAddressType.P2WSH
                    decoded.witnessVersion == 1 && decoded.program.size == 32 -> BitcoinAddressType.P2TR
                    else -> throw IllegalArgumentException("unsupported witness version ${decoded.witnessVersion}")
                }

            val versionOpcode = if (decoded.witnessVersion == 0) 0x00 else 0x50 + decoded.witnessVersion
            val script = ByteArray(2 + decoded.program.size)
            script[0] = versionOpcode.toByte()
            script[1] = decoded.program.size.toByte()
            decoded.program.copyInto(script, 2)

            return BitcoinAddress(lower, type, script)
        }

        private fun parseBase58(address: String): BitcoinAddress {
            val payload = Base58.decodeCheck(address)
            require(payload.size == 21) { "invalid address length" }
            val hash = payload.copyOfRange(1, 21)

            return when (payload[0]) {
                P2PKH_VERSION -> {
                    // OP_DUP OP_HASH160 <20> OP_EQUALVERIFY OP_CHECKSIG
                    val script = byteArrayOf(OP_DUP, OP_HASH160, PUSH_20) + hash + byteArrayOf(OP_EQUALVERIFY, OP_CHECKSIG)
                    BitcoinAddress(address, BitcoinAddressType.P2PKH, script)
                }

                P2SH_VERSION -> {
                    // OP_HASH160 <20> OP_EQUAL
                    val script = byteArrayOf(OP_HASH160, PUSH_20) + hash + byteArrayOf(OP_EQUAL)
                    BitcoinAddress(address, BitcoinAddressType.P2SH, script)
                }

                else -> {
                    throw IllegalArgumentException("not a mainnet address (version byte ${byteArrayOf(payload[0]).toHexKey()})")
                }
            }
        }

        /** `OP_n PUSH(2..40 bytes)`: BIP-141's witness program shape. */
        private fun isWitnessProgram(script: ByteArray): Boolean {
            if (script.size !in 4..42) return false
            val version = script[0].toInt() and 0xFF
            if (version != 0 && version !in 0x51..0x60) return false
            return (script[1].toInt() and 0xFF) + 2 == script.size
        }

        private fun compactSizeLength(n: Int): Int =
            when {
                n < 0xFD -> 1
                n <= 0xFFFF -> 3
                else -> 5
            }
    }
}
