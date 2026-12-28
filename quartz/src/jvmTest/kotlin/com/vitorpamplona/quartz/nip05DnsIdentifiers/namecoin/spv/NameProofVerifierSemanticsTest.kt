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

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NameProofVerifierSemanticsTest {
    private val identifier = "d/example".toByteArray()
    private val sibling = ByteArray(32) { 0xab.toByte() }

    @Test
    fun matchesElectrumNmcGoldenTransaction() {
        val tx = makeTx()
        assertEquals(
            "007100000111111111111111111111111111111111111111111111111111111111111111110000000000feffffff0140420f0000000000435209642f6578616d706c6514525252525252525252525252525252525252525207696e697469616c6d6d76a914000000000000000000000000000000000000000088ac00000000",
            tx.raw.toHex(),
        )
        assertEquals("6e08db2e1124fc96d2eb336e84761c4d5ba169bf522b62c070233be0fb04dcba", tx.txidHex)
        val proof = entry(tx, 100)
        assertEquals(tx.txidHex, verify(listOf(proof.first), chain(100, proof)).txid)
    }

    @Test
    fun validFirstupdateAndMultiUpdateChain() {
        val oldest = makeTx(value = "initial")
        val middle = makeTx(op = 0x53, value = "middle", previous = oldest)
        val newest = makeTx(op = 0x53, value = "newest", previous = middle)
        val newestEntry = entry(newest, 48_020)
        val middleEntry = entry(middle, 48_010)
        val oldestEntry = entry(oldest, 48_000)
        val result =
            NameProofVerifier.verify(
                identifier,
                listOf(newestEntry.first, middleEntry.first, oldestEntry.first),
                chain(48_020, newestEntry, middleEntry, oldestEntry),
            )
        assertEquals(newest.txidHex, result.txid)
        assertEquals(48_020, result.height)
        assertEquals(0, result.nameVout)
        assertContentEquals("newest".toByteArray(), result.value)
        assertEquals(36_000, result.expiresIn)
    }

    @Test
    fun acceptsCanonicalEmptyFirstupdateAndUpdateValues() {
        val oldest = makeTx(value = "")
        val newest = makeTx(op = 0x53, value = "", previous = oldest)
        val newestEntry = entry(newest, 48_010)
        val oldestEntry = entry(oldest, 48_000)

        val result =
            verify(
                listOf(newestEntry.first, oldestEntry.first),
                chain(48_010, newestEntry, oldestEntry),
            )

        assertContentEquals(ByteArray(0), result.value)
        assertEquals(newest.txidHex, result.txid)
    }

    @Test
    fun acceptsCanonicalNamePushBoundaries() {
        for (size in listOf(75, 76, 255)) {
            val name = "d/" + "x".repeat(size - 2)
            val transaction = makeTx(name = name)
            val proof = entry(transaction, 100)

            val verified =
                NameProofVerifier.verify(
                    name.toByteArray(),
                    listOf(proof.first),
                    chain(100, proof),
                )

            assertContentEquals(name.toByteArray(), verified.name)
        }
    }

    @Test
    fun acceptsCoreCompatibleDropAndNopSequences() {
        val firstUpdateSequences =
            listOf(
                byteArrayOf(0x61, 0x6d, 0x6d), // NOP before the canonical drops.
                byteArrayOf(0x75, 0x61, 0x6d, 0x75),
            )
        firstUpdateSequences.forEach { terminators ->
            val transaction = makeTx(terminators = terminators)
            val proof = entry(transaction, 100)

            assertEquals(transaction.txidHex, verify(listOf(proof.first), chain(100, proof)).txid)
        }

        val nameNew = makeTx(op = 0x51, terminators = byteArrayOf(0x61, 0x6d, 0x75))
        val nameNewProof = entry(nameNew, 100)
        val nameNewFailure =
            assertFailsWith<NameProofException> {
                verify(listOf(nameNewProof.first), chain(100, nameNewProof))
            }
        assertEquals("wrong name operation", nameNewFailure.message)

        val oldest = makeTx()
        val newest =
            makeTx(
                op = 0x53,
                value = "newest",
                previous = oldest,
                terminators = byteArrayOf(0x75, 0x61, 0x6d, 0x75),
            )
        val newestEntry = entry(newest, 110)
        val oldestEntry = entry(oldest, 100)

        val result =
            verify(
                listOf(newestEntry.first, oldestEntry.first),
                chain(110, newestEntry, oldestEntry),
            )
        assertContentEquals("newest".toByteArray(), result.value)
    }

    @Test
    fun ignoresArbitraryAndMalformedAddressTailsAfterNamePrefix() {
        val tails =
            listOf(
                byteArrayOf(0x4c),
                byteArrayOf(0x02, 0x01),
                byteArrayOf(0xff.toByte(), 0x61, 0x00),
            )

        tails.forEach { tail ->
            val transaction = makeTx(addressTail = tail)
            val proof = entry(transaction, 100)

            assertEquals(transaction.txidHex, verify(listOf(proof.first), chain(100, proof)).txid)
        }
    }

    @Test
    fun rejectsMalformedCoreNamePrefixesAndUnrelatedScripts() {
        val rand = ByteArray(20) { 0x52 }
        val value = "initial".toByteArray()
        val scripts =
            listOf(
                rawNameScript(0x51, emptyList(), byteArrayOf(0x6d)),
                rawNameScript(0x52, listOf(identifier, rand), byteArrayOf(0x6d, 0x6d)),
                rawNameScript(0x53, listOf(identifier), byteArrayOf(0x6d, 0x75)),
                rawNameScript(0x52, listOf(identifier, rand, value, ByteArray(1)), byteArrayOf(0x6d, 0x6d)),
                rawNameScript(0x52, listOf(identifier, rand, value), byteArrayOf()),
                byteArrayOf(0x52, 0x09, 0x64),
                byteArrayOf(0x52, 0x76, 0x6d, 0x6d),
                byteArrayOf(0x76, 0xa9.toByte(), 0x14) + ByteArray(20) + byteArrayOf(0x88.toByte(), 0xac.toByte()),
            )

        scripts.forEach { script ->
            val transaction = makeTx(scriptOverride = script)
            val proof = entry(transaction, 100)

            assertFailsWith<NameProofException> {
                verify(listOf(proof.first), chain(100, proof))
            }
        }
    }

    @Test
    fun rejectsMerkleSubstitutionPositionAndMissingHeader() {
        val tx = makeTx()
        val valid = entry(tx, 100)
        val other = entry(makeTx(value = "other"), 100)
        assertFails { verify(listOf(valid.first.copy(rawTransaction = other.first.rawTransaction)), chain(100, valid)) }
        assertFails { verify(listOf(valid.first.copy(merklePosition = 1)), chain(100, valid)) }
        assertFails { verify(listOf(valid.first.copy(merkleBranch = listOf(ByteArray(32) { 0xcd.toByte() }))), chain(100, valid)) }
        assertFails { verify(listOf(valid.first), chain(100, valid).copy(headers = emptyMap())) }
        assertFails {
            verify(
                listOf(
                    valid.first.copy(
                        checkpointHeader =
                            valid.second.raw
                                .copyOf()
                                .also { it[0] = 1 },
                    ),
                ),
                chain(100, valid),
            )
        }
    }

    @Test
    fun rejectsWrongNameVersionAmountAndMultipleOutputs() {
        val fixtures =
            listOf(
                makeTx(name = "d/other"),
                makeTx(version = 2),
                makeTx(amount = 1),
                makeTx(multipleNameOutputs = true),
                makeTx(op = 0x51),
            )
        fixtures.forEach { tx ->
            val proof = entry(tx, 212_500)
            assertFails { verify(listOf(proof.first), chain(212_500, proof)) }
        }
        val early = entry(makeTx(amount = 0), 212_499)
        assertEquals(0L, verify(listOf(early.first), chain(212_499, early)).amount)
        val modern = entry(makeTx(amount = 0), 212_500)
        assertFails { verify(listOf(modern.first), chain(212_500, modern)) }
    }

    @Test
    fun rejectsDisconnectedDuplicateAndOutOfOrderChains() {
        val oldest = makeTx()
        val newest = makeTx(op = 0x53, previous = oldest, duplicateInput = true)
        val oldProof = entry(oldest, 100)
        val newProof = entry(newest, 110)
        assertFails { verify(listOf(newProof.first, oldProof.first), chain(110, newProof, oldProof)) }
        assertFails { verify(listOf(oldProof.first, newProof.first), chain(110, newProof, oldProof)) }
        assertFails { verify(listOf(newProof.first, newProof.first), chain(110, newProof)) }

        val disconnected = makeTx(op = 0x53, previous = null)
        val disconnectedProof = entry(disconnected, 110)
        assertFails { verify(listOf(disconnectedProof.first, oldProof.first), chain(110, disconnectedProof, oldProof)) }
    }

    @Test
    fun enforcesProofTerminationAndOperationOrdering() {
        val oldest = makeTx()
        val nonUpdate = makeTx(previous = oldest)
        val oldProof = entry(oldest, 100)
        val newProof = entry(nonUpdate, 110)
        assertFails { verify(listOf(newProof.first, oldProof.first), chain(110, newProof, oldProof)) }
        val unanchored = entry(makeTx(op = 0x53), 100)
        assertFails { verify(listOf(unanchored.first), chain(100, unanchored)) }
    }

    @Test
    fun enforcesUpdateAndTipExpirationBoundaries() {
        val oldest = makeTx()
        val newest = makeTx(op = 0x53, previous = oldest)
        val oldProof = entry(oldest, 48_000)
        val expiredGap = entry(newest, 84_000)
        assertFails { verify(listOf(expiredGap.first, oldProof.first), chain(84_000, expiredGap, oldProof)) }
        val validGap = entry(newest, 83_999)
        verify(listOf(validGap.first, oldProof.first), chain(83_999, validGap, oldProof))
        val expiredAtTip = entry(makeTx(), 48_000)
        assertEquals(0, verify(listOf(expiredAtTip.first), chain(84_000, expiredAtTip)).expiresIn)
        assertEquals(1, verify(listOf(expiredAtTip.first), chain(83_999, expiredAtTip)).expiresIn)
    }

    @Test
    fun usesCoreHeightDependentExpirationAndRegtestRules() {
        assertEquals(12_000, NameProofVerifier.expirationAt(23_999, NamecoinNetwork.MAINNET))
        assertEquals(12_000, NameProofVerifier.expirationAt(24_000, NamecoinNetwork.MAINNET))
        assertEquals(12_001, NameProofVerifier.expirationAt(24_001, NamecoinNetwork.MAINNET))
        assertEquals(36_000, NameProofVerifier.expirationAt(48_000, NamecoinNetwork.MAINNET))
        assertEquals(30, NameProofVerifier.expirationAt(100, NamecoinNetwork.REGTEST))
    }

    @Test
    fun rejectsTruncatedAndTrailingTransactions() {
        val tx = makeTx()
        val proof = entry(tx, 100)
        assertFails { verify(listOf(proof.first.copy(rawTransaction = tx.raw.copyOf(tx.raw.size - 1))), chain(100, proof)) }
        assertFails { verify(listOf(proof.first.copy(rawTransaction = tx.raw + 0)), chain(100, proof)) }
    }

    @Test
    fun segwitTxidExcludesWitness() {
        val legacy = makeTx()
        val segwitRaw = legacy.raw.copyOfRange(0, 4) + byteArrayOf(0, 1) + legacy.raw.copyOfRange(4, legacy.raw.size - 4) + byteArrayOf(1, 1, 0) + legacy.raw.copyOfRange(legacy.raw.size - 4, legacy.raw.size)
        val segwit = TestTx(segwitRaw, legacy.txid, legacy.txidHex)
        val proof = entry(segwit, 100)
        assertEquals(legacy.txidHex, verify(listOf(proof.first), chain(100, proof)).txid)
    }

    @Test
    fun rejectsSuperfluousEmptyWitnessSerialization() {
        val legacy = makeTx()
        val segwitRaw =
            legacy.raw.copyOfRange(0, 4) +
                byteArrayOf(0, 1) +
                legacy.raw.copyOfRange(4, legacy.raw.size - 4) +
                byteArrayOf(0) +
                legacy.raw.copyOfRange(legacy.raw.size - 4, legacy.raw.size)
        val proof = entry(TestTx(segwitRaw, legacy.txid, legacy.txidHex), 100)
        assertFails { verify(listOf(proof.first), chain(100, proof)) }
    }

    private companion object {
        val TEST_CHECKPOINT =
            NamecoinCheckpoint(
                height = 0,
                rawHeaderHex = "00".repeat(80),
                blockHash = "00".repeat(32),
                chainWork = "00".repeat(32),
                headerTreeRoot = "00".repeat(32),
            )
    }

    private fun verify(
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
    ) = NameProofVerifier.verify(identifier, entries, chain)

    private fun assertFails(block: () -> Unit) {
        assertFailsWith<NameProofException> { block() }
    }

    private fun chain(
        tip: Int,
        vararg proofs: Pair<NameProofEntry, AuthenticatedHeader>,
    ) = AuthenticatedChainView(
        tipHeight = tip,
        bestBlockHash = "00".repeat(32),
        headers = proofs.associate { it.first.height to it.second },
        maxCheckpoint = 0,
        checkpoint = TEST_CHECKPOINT,
        chainWork = "00".repeat(32),
    )

    private fun entry(
        tx: TestTx,
        height: Int,
        position: Int = 0,
    ): Pair<NameProofEntry, AuthenticatedHeader> {
        val root = if (position == 0) sha256d(tx.txid + sibling) else sha256d(sibling + tx.txid)
        val header = ByteArray(80).also { root.copyInto(it, 36) }
        return NameProofEntry(height, tx.raw, listOf(sibling), position) to AuthenticatedHeader(header)
    }

    private data class TestTx(
        val raw: ByteArray,
        val txid: ByteArray,
        val txidHex: String,
    )

    private fun makeTx(
        op: Int = 0x52,
        name: String = "d/example",
        value: String = "initial",
        previous: TestTx? = null,
        version: Long = 0x7100,
        amount: Long = 1_000_000,
        multipleNameOutputs: Boolean = false,
        duplicateInput: Boolean = false,
        terminators: ByteArray? = null,
        addressTail: ByteArray? = null,
        scriptOverride: ByteArray? = null,
    ): TestTx {
        val output = ByteArrayOutputStream()
        output.write(le(version, 4))
        output.write(if (duplicateInput) 2 else 1)
        repeat(if (duplicateInput) 2 else 1) {
            output.write(previous?.txid ?: ByteArray(32) { 0x11 })
            output.write(le(0, 4))
            output.write(0)
            output.write(le(0xfffffffe, 4))
        }
        val script = scriptOverride ?: nameScript(op, name.toByteArray(), value.toByteArray(), terminators, addressTail)
        output.write(if (multipleNameOutputs) 2 else 1)
        repeat(if (multipleNameOutputs) 2 else 1) {
            output.write(le(amount, 8))
            if (script.size < 0xfd) {
                output.write(script.size)
            } else {
                output.write(0xfd)
                output.write(le(script.size.toLong(), 2))
            }
            output.write(script)
        }
        output.write(le(0, 4))
        val raw = output.toByteArray()
        val txid = sha256d(raw)
        return TestTx(raw, txid, txid.reversedArray().toHex())
    }

    private fun nameScript(
        op: Int,
        name: ByteArray,
        value: ByteArray,
        terminators: ByteArray? = null,
        addressTail: ByteArray? = null,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(op)
        if (op == 0x51) {
            push(output, ByteArray(20) { 0x43 })
        } else {
            push(output, name)
            if (op == 0x52) push(output, ByteArray(20) { 0x52 })
            push(output, value)
        }
        if (terminators != null) {
            output.write(terminators)
        } else {
            output.write(0x6d)
            if (op != 0x51) output.write(if (op == 0x52) 0x6d else 0x75)
        }
        if (addressTail != null) {
            output.write(addressTail)
        } else {
            output.write(byteArrayOf(0x76, 0xa9.toByte(), 0x14))
            output.write(ByteArray(20))
            output.write(byteArrayOf(0x88.toByte(), 0xac.toByte()))
        }
        return output.toByteArray()
    }

    private fun rawNameScript(
        op: Int,
        args: List<ByteArray>,
        terminators: ByteArray,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(op)
        args.forEach { push(output, it) }
        output.write(terminators)
        return output.toByteArray()
    }

    private fun push(
        output: ByteArrayOutputStream,
        value: ByteArray,
    ) {
        if (value.size <= 75) {
            output.write(value.size)
        } else {
            require(value.size <= 255)
            output.write(0x4c)
            output.write(value.size)
        }
        output.write(value)
    }

    private fun le(
        value: Long,
        bytes: Int,
    ): ByteArray = ByteArray(bytes) { index -> ((value ushr (index * 8)) and 0xff).toByte() }

    private fun sha256d(value: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(digest.digest(value))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
