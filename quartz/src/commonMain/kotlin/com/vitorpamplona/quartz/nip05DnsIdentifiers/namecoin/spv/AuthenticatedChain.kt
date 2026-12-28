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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.spv

enum class NamecoinNetwork {
    MAINNET,
    TESTNET,
    REGTEST,
}

data class AuthenticatedHeader(
    val raw: ByteArray,
)

/** A caller-authenticated view consumed by name-proof verification. */
data class AuthenticatedChainView(
    val tipHeight: Int,
    val bestBlockHash: String,
    val headers: Map<Int, AuthenticatedHeader>,
    val network: NamecoinNetwork = NamecoinNetwork.MAINNET,
    val maxCheckpoint: Int = NamecoinCheckpoint.MAINNET.height,
    val checkpoint: NamecoinCheckpoint = NamecoinCheckpoint.MAINNET,
    val chainWork: String,
)

class ValidatedNamecoinChain internal constructor(
    val checkpoint: NamecoinCheckpoint,
    val headers: Map<Int, NamecoinHeader>,
    val tipHeight: Int,
    internal val cumulativeWork: UInt256,
) {
    val bestBlockHash: String
        get() = headers.getValue(tipHeight).blockHash

    val chainWork: String
        get() = cumulativeWork.toHex()

    fun hasMoreWorkThan(other: ValidatedNamecoinChain): Boolean {
        requireSameAnchor(other)
        return cumulativeWork > other.cumulativeWork
    }

    fun asAuthenticatedChainView(): AuthenticatedChainView =
        AuthenticatedChainView(
            tipHeight = tipHeight,
            bestBlockHash = bestBlockHash,
            headers = headers.mapValues { AuthenticatedHeader(it.value.pure80.copyOf()) },
            maxCheckpoint = checkpoint.height,
            checkpoint = checkpoint,
            chainWork = chainWork,
        )

    private fun requireSameAnchor(other: ValidatedNamecoinChain) {
        if (checkpoint != other.checkpoint) throw NamecoinSpvException("cannot compare chains with different checkpoints")
    }

    companion object {
        /** Selects strictly by cumulative work; ties retain the first candidate, like first-seen chain selection. */
        fun selectBest(candidates: List<ValidatedNamecoinChain>): ValidatedNamecoinChain {
            if (candidates.isEmpty()) throw NamecoinSpvException("no candidate chains")
            var best = candidates.first()
            candidates.drop(1).forEach { candidate ->
                best.requireSameAnchor(candidate)
                if (candidate.cumulativeWork > best.cumulativeWork) best = candidate
            }
            return best
        }
    }
}
