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

object NamecoinChainValidator {
    private const val RETARGET_INTERVAL = 2016
    private const val AUXPOW_START_HEIGHT = 19_200
    private const val TARGET_TIMESPAN = 14L * 24 * 60 * 60
    private const val MAX_FUTURE_SECONDS = 2L * 60 * 60

    /**
     * Validates a mainnet candidate from a pinned anchor. The ten ancestors are committed by
     * the anchor's prevhash chain and supply its initial MTP window. PoW/nBits/MTP/future-time
     * checks are applied to every post-anchor header; the anchor itself is trusted only by pin.
     */
    fun validate(
        preCheckpointHeaders: List<NamecoinHeader>,
        anchorHeader: NamecoinHeader,
        postCheckpointHeaders: List<NamecoinHeader>,
        nowEpochSeconds: Long,
        checkpoint: NamecoinCheckpoint = NamecoinCheckpoint.MAINNET,
    ): ValidatedNamecoinChain {
        if (preCheckpointHeaders.size != NamecoinCheckpoint.PRE_CHECKPOINT_HEADERS) {
            throw NamecoinSpvException("exactly ten pre-checkpoint headers are required for MTP")
        }
        if (postCheckpointHeaders.size > NamecoinCheckpoint.MAX_POST_CHECKPOINT_HEADERS) {
            throw NamecoinSpvException("post-checkpoint header work budget exceeded")
        }
        if (checkpoint.height % RETARGET_INTERVAL != 0 || checkpoint.height < NamecoinCheckpoint.PRE_CHECKPOINT_HEADERS) {
            throw NamecoinSpvException("checkpoint is not a usable retarget anchor")
        }
        if (nowEpochSeconds < 0 || nowEpochSeconds > Long.MAX_VALUE - MAX_FUTURE_SECONDS) {
            throw NamecoinSpvException("invalid injected clock")
        }
        val pinnedRaw = checkpoint.rawHeaderHex.spvHexToByteArray()
        if (pinnedRaw.size != 80 || !anchorHeader.pure80.contentEquals(pinnedRaw)) {
            throw NamecoinSpvException("anchor raw header does not match checkpoint pin")
        }
        if (!anchorHeader.blockHash.equals(checkpoint.blockHash, ignoreCase = true)) {
            throw NamecoinSpvException("anchor block hash does not match checkpoint pin")
        }

        val headers = LinkedHashMap<Int, NamecoinHeader>(preCheckpointHeaders.size + postCheckpointHeaders.size + 1)
        preCheckpointHeaders.forEachIndexed { index, header ->
            headers[checkpoint.height - preCheckpointHeaders.size + index] = header
        }
        headers[checkpoint.height] = anchorHeader
        for (height in checkpoint.height - preCheckpointHeaders.size + 1..checkpoint.height) {
            val previous = headers.getValue(height - 1)
            val current = headers.getValue(height)
            if (!current.previousBlockHash.contentEquals(previous.hashInternal)) {
                throw NamecoinSpvException("pre-checkpoint/anchor prevhash linkage failure at $height")
            }
        }

        var work = UInt256.fromHex(checkpoint.chainWork)
        postCheckpointHeaders.forEachIndexed { index, header ->
            val height = checkpoint.height + 1 + index
            val previous = headers.getValue(height - 1)
            if (!header.completeSerialization) throw NamecoinSpvException("post-checkpoint header lacks full AuxPoW serialization")
            if (!header.previousBlockHash.contentEquals(previous.hashInternal)) {
                throw NamecoinSpvException("post-checkpoint prevhash linkage failure at $height")
            }
            if (header.isLegacy) throw NamecoinSpvException("legacy header after AuxPoW start")
            val expectedBits = expectedNextBits(height, headers)
            if (header.bits != expectedBits) throw NamecoinSpvException("incorrect nBits at $height")
            if (header.timestamp <= medianTimePast(height - 1, headers)) {
                throw NamecoinSpvException("header timestamp is not greater than previous MTP at $height")
            }
            if (header.timestamp > nowEpochSeconds + MAX_FUTURE_SECONDS) {
                throw NamecoinSpvException("header timestamp is too far in the future at $height")
            }
            header.verifyProofOfWork()
            work = work.add(UInt256.work(header.bits))
            headers[height] = header
        }
        val tip = checkpoint.height + postCheckpointHeaders.size
        return ValidatedNamecoinChain(checkpoint, headers, tip, work)
    }

    internal fun expectedNextBits(
        height: Int,
        headers: Map<Int, NamecoinHeader>,
    ): Long {
        val lastHeight = height - 1
        val last = headers[height - 1] ?: throw NamecoinSpvException("missing previous header for nBits")
        if (height % RETARGET_INTERVAL != 0) return last.bits
        // Core uses h-2017 after AuxPoW start (nBlocksBack=2016), not Bitcoin's usual h-2016.
        val blocksBack =
            if (lastHeight >= AUXPOW_START_HEIGHT && height > RETARGET_INTERVAL) RETARGET_INTERVAL else RETARGET_INTERVAL - 1
        val firstHeight = lastHeight - blocksBack
        val first = headers[firstHeight] ?: throw NamecoinSpvException("missing retarget first header at $firstHeight")
        return calculateRetargetBits(last.bits, last.timestamp, first.timestamp)
    }

    /** Core CalculateNextWorkRequired, including actual-timespan clamp and compact rounding. */
    fun calculateRetargetBits(
        previousBits: Long,
        previousTimestamp: Long,
        firstTimestamp: Long,
    ): Long {
        val actualTimespan = (previousTimestamp - firstTimestamp).coerceIn(TARGET_TIMESPAN / 4, TARGET_TIMESPAN * 4)
        var target =
            UInt256
                .fromCompact(previousBits)
                .value
                .multiplyTimespan(actualTimespan)
                .divide(UInt256.fromSmall(TARGET_TIMESPAN))
        if (target > UInt256.MAINNET_POW_LIMIT) target = UInt256.MAINNET_POW_LIMIT
        return target.toCompact()
    }

    private fun medianTimePast(
        previousHeight: Int,
        headers: Map<Int, NamecoinHeader>,
    ): Long {
        val times = LongArray(11) { index -> headers[previousHeight - index]?.timestamp ?: throw NamecoinSpvException("missing MTP ancestor") }
        times.sort()
        return times[5]
    }
}
