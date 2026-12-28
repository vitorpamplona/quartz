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

/** A complete serialized Namecoin header, or a pinned/proven pure 80-byte header. */
class NamecoinHeader internal constructor(
    /** Exactly the bytes parsed; for pure-only headers this is the same as pure80. */
    val serialized: ByteArray,
    val pure80: ByteArray,
    val version: Int,
    val previousBlockHash: ByteArray,
    val merkleRoot: ByteArray,
    val timestamp: Long,
    val bits: Long,
    val nonce: Long,
    val auxPow: NamecoinAuxPow?,
    internal val completeSerialization: Boolean,
) {
    val chainId: Int
        get() = version / VERSION_CHAIN_START

    val hasAuxPowVersion: Boolean
        get() = version and VERSION_AUXPOW != 0

    val isLegacy: Boolean
        get() = version == 1

    val hashInternal: ByteArray by lazy { SpvHash.sha256d(pure80) }

    val blockHash: String by lazy { SpvHash.displayHash(hashInternal) }

    /** Verifies the header's own PoW and, when present, the complete Core AuxPoW relation. */
    fun verifyProofOfWork() = NamecoinProofOfWork.verify(this)

    companion object {
        internal const val VERSION_AUXPOW = 1 shl 8
        internal const val VERSION_CHAIN_START = 1 shl 16
        private const val MAX_SERIALIZED_HEADER_BYTES = 1_000_000

        /** Use only for a pinned checkpoint or a header authenticated by an Electrum header-tree proof. */
        fun fromPure80(raw: ByteArray): NamecoinHeader {
            if (raw.size != 80) throw NamecoinSpvException("pure Namecoin header must be exactly 80 bytes")
            return fromPureBytes(raw.copyOf(), completeSerialization = false)
        }

        /** Parses one complete header and rejects missing AuxPoW or trailing bytes. */
        fun parse(raw: ByteArray): NamecoinHeader {
            if (raw.size < 80 || raw.size > MAX_SERIALIZED_HEADER_BYTES) throw NamecoinSpvException("invalid serialized header size")
            val reader = SpvReader(raw)
            val header = parseOne(reader)
            if (reader.remaining != 0) throw NamecoinSpvException("trailing bytes after serialized header")
            return header
        }

        /** Electrum blockchain.block.headers is concatenated with no per-header length prefix. */
        fun parseConcatenated(
            raw: ByteArray,
            expectedCount: Int,
            maximumCount: Int = NamecoinCheckpoint.MAX_POST_CHECKPOINT_HEADERS,
        ): List<NamecoinHeader> {
            if (expectedCount < 0 || maximumCount < 0 || expectedCount > maximumCount) {
                throw NamecoinSpvException("invalid concatenated header count")
            }
            if (expectedCount > 0 && raw.size < expectedCount * 80) throw NamecoinSpvException("truncated concatenated headers")
            val reader = SpvReader(raw)
            val result = ArrayList<NamecoinHeader>(expectedCount)
            repeat(expectedCount) { result += parseOne(reader) }
            if (reader.remaining != 0) throw NamecoinSpvException("concatenated headers have wrong count or trailing bytes")
            return result
        }

        private fun parseOne(reader: SpvReader): NamecoinHeader {
            val start = reader.position
            val pure = reader.bytes(80)
            val version = littleEndianInt(pure, 0)
            val auxPow = if (version and VERSION_AUXPOW != 0) parseAuxPow(reader) else null
            return fromPureBytes(
                pure,
                completeSerialization = true,
                auxPow = auxPow,
                serialized = reader.data.copyOfRange(start, reader.position),
            )
        }

        private fun fromPureBytes(
            pure: ByteArray,
            completeSerialization: Boolean,
            auxPow: NamecoinAuxPow? = null,
            serialized: ByteArray = pure,
        ): NamecoinHeader =
            NamecoinHeader(
                serialized = serialized,
                pure80 = pure,
                version = littleEndianInt(pure, 0),
                previousBlockHash = pure.copyOfRange(4, 36),
                merkleRoot = pure.copyOfRange(36, 68),
                timestamp = littleEndianLong(pure, 68),
                bits = littleEndianLong(pure, 72),
                nonce = littleEndianLong(pure, 76),
                auxPow = auxPow,
                completeSerialization = completeSerialization,
            )

        private fun parseAuxPow(reader: SpvReader): NamecoinAuxPow {
            val coinbaseStart = reader.position
            val coinbase = parseSpvTransaction(reader, requireInputs = false, requireOutputs = false)
            val coinbaseEnd = reader.position
            reader.skip(32) // Legacy CMerkleTx hashBlock; Core deliberately does not inspect it.
            val coinbaseBranch = readBranch(reader, maximum = null)
            reader.u32() // Legacy parent coinbase index; Core reads but deliberately does not validate it.
            val chainBranch = readBranch(reader, maximum = 30)
            val chainIndex = reader.u32()
            if (chainIndex > Int.MAX_VALUE) throw NamecoinSpvException("negative or overflowing AuxPoW chain index")
            val parent = fromPure80(reader.bytes(80))
            return NamecoinAuxPow(
                coinbaseTransaction = reader.data.copyOfRange(coinbaseStart, coinbaseEnd),
                coinbaseMerkleBranch = coinbaseBranch,
                chainMerkleBranch = chainBranch,
                chainIndex = chainIndex.toInt(),
                parentHeader = parent,
                coinbase = coinbase,
            )
        }

        private fun readBranch(
            reader: SpvReader,
            maximum: Int?,
        ): List<ByteArray> {
            val count = reader.compactSize()
            if (count < 0 || count > Int.MAX_VALUE || count > reader.remaining / 32 || (maximum != null && count > maximum)) {
                throw NamecoinSpvException("invalid AuxPoW Merkle branch length")
            }
            return List(count.toInt()) { reader.bytes(32) }
        }

        private fun littleEndianLong(
            raw: ByteArray,
            offset: Int,
        ): Long =
            (raw[offset].toLong() and 0xff) or
                ((raw[offset + 1].toLong() and 0xff) shl 8) or
                ((raw[offset + 2].toLong() and 0xff) shl 16) or
                ((raw[offset + 3].toLong() and 0xff) shl 24)

        private fun littleEndianInt(
            raw: ByteArray,
            offset: Int,
        ): Int = littleEndianLong(raw, offset).toInt()
    }
}

class NamecoinAuxPow internal constructor(
    val coinbaseTransaction: ByteArray,
    val coinbaseMerkleBranch: List<ByteArray>,
    val chainMerkleBranch: List<ByteArray>,
    val chainIndex: Int,
    val parentHeader: NamecoinHeader,
    internal val coinbase: SpvTransaction,
)

internal object NamecoinProofOfWork {
    private const val NAMECOIN_CHAIN_ID = 1
    private val MERGED_MINING_HEADER = byteArrayOf(0xfa.toByte(), 0xbe.toByte(), 0x6d, 0x6d)

    fun verify(header: NamecoinHeader) {
        if (!header.completeSerialization) throw NamecoinSpvException("pure-only header has no complete PoW serialization")
        if (!header.isLegacy && header.chainId != NAMECOIN_CHAIN_ID) throw NamecoinSpvException("wrong Namecoin chain ID")
        val auxPow = header.auxPow
        if (auxPow == null) {
            if (header.hasAuxPowVersion) throw NamecoinSpvException("AuxPoW version bit has no AuxPoW payload")
            checkHash(header.hashInternal, header.bits)
            return
        }
        if (!header.hasAuxPowVersion) throw NamecoinSpvException("AuxPoW payload without AuxPoW version bit")
        if (auxPow.parentHeader.hasAuxPowVersion) throw NamecoinSpvException("AuxPoW parent has AuxPoW version bit")
        if (auxPow.parentHeader.chainId == NAMECOIN_CHAIN_ID) throw NamecoinSpvException("AuxPoW parent has Namecoin chain ID")
        checkHash(auxPow.parentHeader.hashInternal, header.bits)
        checkAuxPow(header, auxPow)
    }

    private fun checkHash(
        internalHash: ByteArray,
        bits: Long,
    ) {
        val target = UInt256.checkedTarget(bits)
        val numericDisplayHash = UInt256.fromBigEndian(internalHash.reversedArray())
        if (numericDisplayHash > target) throw NamecoinSpvException("proof of work does not meet target")
    }

    private fun checkAuxPow(
        header: NamecoinHeader,
        auxPow: NamecoinAuxPow,
    ) {
        if (auxPow.chainMerkleBranch.size > 30) throw NamecoinSpvException("AuxPoW chain Merkle branch is too long")
        val coinbaseRoot = merkleBranch(SpvHash.sha256d(auxPow.coinbase.legacySerialization), auxPow.coinbaseMerkleBranch, 0)
        if (!coinbaseRoot.contentEquals(auxPow.parentHeader.merkleRoot)) {
            throw NamecoinSpvException("AuxPoW coinbase is not committed by parent header")
        }
        if (auxPow.coinbase.inputs.isEmpty()) throw NamecoinSpvException("AuxPoW coinbase has no inputs")
        val script =
            auxPow.coinbase.inputs
                .first()
                .script
        val auxRoot = merkleBranch(header.hashInternal, auxPow.chainMerkleBranch, auxPow.chainIndex)
        val committedRoot = auxRoot.reversedArray()
        val rootPosition = indexOf(script, committedRoot, 0)
        if (rootPosition < 0) throw NamecoinSpvException("AuxPoW coinbase lacks reversed chain Merkle root")
        val magicPosition = indexOf(script, MERGED_MINING_HEADER, 0)
        if (magicPosition >= 0) {
            if (indexOf(script, MERGED_MINING_HEADER, magicPosition + 1) >= 0) {
                throw NamecoinSpvException("AuxPoW coinbase has multiple merged-mining headers")
            }
            if (magicPosition + MERGED_MINING_HEADER.size != rootPosition) {
                throw NamecoinSpvException("AuxPoW merged-mining header is not adjacent to chain root")
            }
        } else if (rootPosition > 20) {
            throw NamecoinSpvException("legacy AuxPoW chain root is after the first 20 script bytes")
        }
        val following = rootPosition + committedRoot.size
        if (script.size - following < 8) throw NamecoinSpvException("AuxPoW coinbase lacks tree size and nonce")
        val height = auxPow.chainMerkleBranch.size
        val expectedSize = 1L shl height
        if (littleEndian32(script, following) != expectedSize) throw NamecoinSpvException("AuxPoW chain tree size mismatch")
        val nonce = littleEndian32(script, following + 4)
        val expectedIndex = getExpectedIndex(nonce, NAMECOIN_CHAIN_ID, height)
        if (auxPow.chainIndex != expectedIndex) throw NamecoinSpvException("AuxPoW chain index mismatch")
    }

    private fun merkleBranch(
        leaf: ByteArray,
        branch: List<ByteArray>,
        index: Int,
    ): ByteArray {
        var hash = leaf
        var remainingIndex = index
        branch.forEach { node ->
            hash = SpvHash.merkleStep(hash, node, remainingIndex and 1 == 1)
            remainingIndex = remainingIndex shr 1
        }
        return hash
    }

    /** Core's uint64_t arithmetic wraps; a power-of-two modulus is an unsigned low-bit mask. */
    internal fun getExpectedIndex(
        nonce: Long,
        chainId: Int,
        height: Int,
    ): Int {
        if (nonce !in 0..0xffffffffL || height !in 0..30) throw NamecoinSpvException("invalid AuxPoW index inputs")
        val modulus = 1L shl height
        val mask = modulus - 1
        var rand = nonce
        rand = rand * 1_103_515_245L + 12_345L
        rand = rand and mask
        rand += chainId
        rand = rand * 1_103_515_245L + 12_345L
        rand = rand and mask
        return rand.toInt()
    }

    private fun indexOf(
        haystack: ByteArray,
        needle: ByteArray,
        start: Int,
    ): Int {
        if (needle.isEmpty()) return start.coerceAtMost(haystack.size)
        var index = start.coerceAtLeast(0)
        while (index <= haystack.size - needle.size) {
            var matched = true
            for (offset in needle.indices) {
                if (haystack[index + offset] != needle[offset]) {
                    matched = false
                    break
                }
            }
            if (matched) return index
            index++
        }
        return -1
    }

    private fun littleEndian32(
        raw: ByteArray,
        offset: Int,
    ): Long =
        (raw[offset].toLong() and 0xff) or
            ((raw[offset + 1].toLong() and 0xff) shl 8) or
            ((raw[offset + 2].toLong() and 0xff) shl 16) or
            ((raw[offset + 3].toLong() and 0xff) shl 24)
}
