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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NamecoinConsensusTest {
    @Test
    fun `mainnet checkpoint matches its raw hash and retarget boundary`() {
        val checkpoint = NamecoinCheckpoint.MAINNET
        val raw = checkpoint.rawHeaderHex.spvHexToByteArray()
        assertEquals(80, raw.size)
        assertEquals(checkpoint.blockHash, NamecoinHeader.fromPure80(raw).blockHash)
        assertEquals(0, checkpoint.height % 2016)
        assertEquals(64, checkpoint.chainWork.length)
        assertEquals(64, checkpoint.headerTreeRoot.length)
    }

    @Test
    fun `Core retarget vector uses h minus 2017 and exact compact truncation`() {
        val previous = pureHeader(timestamp = 1_797_949_747, bits = 0x17033bae)
        val first = pureHeader(timestamp = 1_796_606_530, bits = 0x170359e9)
        val headers = mapOf(856_799 to previous, 854_783 to first)
        assertEquals(0x1703971b, NamecoinChainValidator.expectedNextBits(856_800, headers))
        assertEquals(
            0x1703971b,
            NamecoinChainValidator.calculateRetargetBits(
                previousBits = 0x17033bae,
                previousTimestamp = 1_797_949_747,
                firstTimestamp = 1_796_606_530,
            ),
        )
    }

    @Test
    fun `retarget timespan clamps exactly like Core`() {
        val expectedAtQuarter =
            NamecoinChainValidator.calculateRetargetBits(0x17033bae, 1_000_000, 1_000_000 - 302_400)
        assertEquals(expectedAtQuarter, NamecoinChainValidator.calculateRetargetBits(0x17033bae, 1_000_000, 1_000_000))
        val expectedAtFour =
            NamecoinChainValidator.calculateRetargetBits(0x17033bae, 4_838_400, 0)
        assertEquals(expectedAtFour, NamecoinChainValidator.calculateRetargetBits(0x17033bae, 9_000_000, 0))
    }

    @Test
    fun `fixed width work matches Core chainwork deltas`() {
        assertEquals("000000000000000000000000000000000000000000004f2e2e00d88245ca5004", UInt256.work(0x17033bae).toHex())
        assertEquals("00000000000000000000000000000000000000000000474dda55ca394aebf882", UInt256.work(0x1703971b).toHex())
        val anchorWork = UInt256.fromHex(NamecoinCheckpoint.MAINNET.chainWork)
        val previousWork = UInt256.fromHex("0000000000000000000000000000000000000000d54dd9d64bf6cbf6825d7160")
        assertEquals(UInt256.work(0x1703971b), anchorWork.subtract(previousWork))
        assertEquals(
            "000000000000000000033bae0000000000000000000000000000000000000000",
            UInt256.fromCompact(0x17033bae).value.toHex(),
        )
    }

    @Test
    fun `AuxPoW expected index preserves unsigned nonce arithmetic`() {
        assertEquals(11, NamecoinProofOfWork.getExpectedIndex(2_677_055_472, chainId = 1, height = 4))
        assertEquals(11, NamecoinProofOfWork.getExpectedIndex(0, chainId = 1, height = 4))
        assertTrue(NamecoinProofOfWork.getExpectedIndex(0xffff_ffffL, chainId = 1, height = 30) >= 0)
    }

    private fun pureHeader(
        timestamp: Long,
        bits: Long,
    ): NamecoinHeader {
        val raw = ByteArray(80)
        raw[0] = 4
        raw[1] = 1
        raw[2] = 1
        writeLe32(raw, 68, timestamp)
        writeLe32(raw, 72, bits)
        return NamecoinHeader.fromPure80(raw)
    }

    private fun writeLe32(
        raw: ByteArray,
        offset: Int,
        value: Long,
    ) {
        repeat(4) { index -> raw[offset + index] = (value ushr (index * 8)).toByte() }
    }
}
