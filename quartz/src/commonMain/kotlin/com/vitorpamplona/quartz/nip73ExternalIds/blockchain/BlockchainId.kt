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
package com.vitorpamplona.quartz.nip73ExternalIds.blockchain

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip73ExternalIds.ExternalId
import com.vitorpamplona.quartz.utils.ensure

/**
 * A transaction or an address on a layer-1 chain: `bitcoin:tx:<txid>`,
 * `ethereum:1:address:<address>`. [chainId] is only there for chains that need one.
 */
@Stable
class BlockchainId(
    val blockchain: String,
    val chainId: String?,
    val type: Type,
    val value: String,
    val hint: String? = null,
) : ExternalId {
    enum class Type(
        val code: String,
    ) {
        TRANSACTION("tx"),
        ADDRESS("address"),
        ;

        companion object {
            fun fromCode(code: String) = entries.firstOrNull { it.code == code }
        }
    }

    override fun toScope() = toScope(blockchain, chainId, type, value)

    override fun toKind() = toKind(blockchain, type)

    override fun hint() = hint

    /** The `bitcoin:` transactions and addresses, the ones most wallets and explorers open. */
    fun isBitcoin() = blockchain == BITCOIN

    companion object {
        const val BITCOIN = "bitcoin"
        const val ETHEREUM = "ethereum"

        /** The `k` tag leaves the chain id out: `ethereum:tx` for every EVM chain. */
        fun toKind(
            blockchain: String,
            type: Type,
        ) = blockchain.lowercase() + ":" + type.code

        fun toScope(
            blockchain: String,
            chainId: String?,
            type: Type,
            value: String,
        ) = listOfNotNull(blockchain.lowercase(), chainId, type.code, normalize(blockchain, type, value)).joinToString(":")

        /**
         * Transaction ids and EVM addresses are lower-case hex, and so are bech32 addresses. Any
         * other address (base58: legacy Bitcoin, Solana) is case-sensitive, so it stays as given.
         */
        private fun normalize(
            blockchain: String,
            type: Type,
            value: String,
        ) = when {
            type == Type.TRANSACTION -> if (value.all { it.isHexDigitOr0x() }) value.lowercase() else value
            value.startsWith("0x", ignoreCase = true) -> value.lowercase()
            blockchain.lowercase() == BITCOIN && value.startsWith("bc1", ignoreCase = true) -> value.lowercase()
            else -> value
        }

        private fun Char.isHexDigitOr0x() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F' || this == 'x' || this == 'X'

        fun parse(
            encoded: String,
            hint: String? = null,
        ): BlockchainId? {
            val parts = encoded.split(':')
            ensure(parts.size == 3 || parts.size == 4) { return null }
            ensure(parts[0].isNotEmpty() && parts[0].all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) { return null }
            ensure(parts.last().isNotEmpty()) { return null }
            val chainId = if (parts.size == 4) parts[1].ifEmpty { return null } else null
            val type = Type.fromCode(parts[parts.size - 2]) ?: return null
            return BlockchainId(parts[0], chainId, type, parts.last(), hint)
        }
    }
}
