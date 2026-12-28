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

import com.vitorpamplona.crypto.sha2.sha256
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NameProofPaginationVerifierTest {
    private val identifier = "d/example".encodeToByteArray()
    private val scriptHash = "00".repeat(32)

    @Test
    fun verifiesLinkedSameBlockUpdatesAcrossAPageBoundary() {
        val oldest = makeTx()
        val newest = makeTx(op = 0x53, value = "newest", previous = oldest)
        val (entries, chain) = sameBlock(oldest, newest)
        val firstRaw = wirePage(listOf(entries[0]), expectedId = 3, complete = false, nextCursor = "page-2", chain = chain)
        val secondRaw = wirePage(listOf(entries[1]), expectedId = 4, cursor = "page-2", complete = true, chain = chain)
        val budget = NameProofPageBudget()
        val accumulator = NameProofPageAccumulator(sharedBudget = budget)

        assertFalse(accumulator.accept(parseWirePage(firstRaw, expectedId = 3, cursor = null, budget = budget)))
        assertTrue(accumulator.accept(parseWirePage(secondRaw, expectedId = 4, cursor = "page-2", budget = budget)))
        val history = accumulator.history()
        assertEquals(listOf(1, 0), history.entries.map(NameProofEntry::merklePosition))

        val result = NameProofVerifier.verify(identifier, history, chain)

        assertEquals(newest.txidHex, result.txid)
        assertContentEquals("newest".encodeToByteArray(), result.value)
        assertFailsWith<NameProofException> { NameProofVerifier.verify(identifier, history.entries, chain) }
        assertFailsWith<NameProofException> {
            NameProofVerifier.verify(identifier, history.copy(snapshot = history.snapshot.copy(height = 99)), chain)
        }
    }

    @Test
    fun orderedPreflightDefersPositionsAndVerificationRejectsReversedChain() {
        val oldest = makeTx()
        val newest = makeTx(op = 0x53, previous = oldest)
        val root = sha256d(newest.txid + oldest.txid)
        val chain = chainAt(100, root)
        val reversed =
            listOf(
                NameProofEntry(100, newest.raw, listOf(oldest.txid), 0),
                NameProofEntry(100, oldest.raw, listOf(newest.txid), 1),
            )

        NameProofVerifier.preflightTransactionOrdered(identifier, reversed, chain)
        val failure =
            assertFailsWith<NameProofException> {
                NameProofVerifier.verifyTransactionOrdered(identifier, reversed, chain)
            }
        assertEquals("same-block name updates are not in strictly decreasing transaction order", failure.message)

        val (valid, validChain) = sameBlock(oldest, newest)
        val badProof = valid.mapIndexed { index, entry -> if (index == 0) entry.copy(merkleBranch = listOf(ByteArray(32))) else entry }
        val inclusionFailure =
            assertFailsWith<NameProofException> {
                NameProofVerifier.verifyTransactionOrdered(identifier, badProof, validChain)
            }
        assertEquals("transaction is not included at stated height", inclusionFailure.message)
    }

    @Test
    fun orderedModeRetainsOutpointAndOldestAnchorRules() {
        val anchoredOldest = makeTx()
        val disconnected = makeTx(op = 0x53)
        val (disconnectedEntries, disconnectedChain) = sameBlock(anchoredOldest, disconnected)
        assertFailsWith<NameProofException> {
            NameProofVerifier.verifyTransactionOrdered(identifier, disconnectedEntries, disconnectedChain)
        }

        val unanchoredOldest = makeTx(op = 0x53)
        val newest = makeTx(op = 0x53, previous = unanchoredOldest)
        val (unanchoredEntries, unanchoredChain) = sameBlock(unanchoredOldest, newest)
        assertFailsWith<NameProofException> {
            NameProofVerifier.verifyTransactionOrdered(identifier, unanchoredEntries, unanchoredChain)
        }
    }

    private fun parseWirePage(
        raw: String,
        expectedId: Int,
        cursor: String?,
        budget: NameProofPageBudget = NameProofPageBudget(),
    ): NameProofPage =
        NameProofWire.parsePageResponse(
            raw = raw,
            expectedId = expectedId,
            requestedScriptHash = scriptHash,
            checkpointHeight = 0,
            cursor = cursor,
            maxEntries = 1,
            maxBytes = 64 * 1024,
            maxWireBytes = 64 * 1024,
            maxCursorBytes = NameProofWire.MAX_CURSOR_BYTES,
            wireBytes = raw.encodeToByteArray().size + 1,
            budget = budget,
        )

    private fun wirePage(
        entries: List<NameProofEntry>,
        expectedId: Int,
        complete: Boolean,
        chain: AuthenticatedChainView,
        cursor: String? = null,
        nextCursor: String? = null,
    ): String {
        val updates =
            entries.joinToString(",") { entry ->
                val branch = entry.merkleBranch.joinToString(",") { node -> "\"" + node.reversedArray().toHex() + "\"" }
                "{\"height\":" + entry.height + ",\"tx\":\"" + entry.rawTransaction.toHex() + "\"," +
                    "\"tx_merkle\":{\"merkle\":[" + branch + "],\"pos\":" + entry.merklePosition + "}}"
            }
        val cursorJson = cursor?.let { "\"$it\"" } ?: "null"
        val nextJson = nextCursor?.let { "\"$it\"" } ?: "null"
        val terminalJson = if (complete) "\"history_end\"" else "null"
        val snapshotHeight = chain.tipHeight
        val snapshotHash = chain.bestBlockHash
        return "{\"jsonrpc\":\"2.0\",\"id\":$expectedId,\"result\":{\"version\":1," +
            "\"scripthash\":\"$scriptHash\",\"cp_height\":0,\"cursor\":$cursorJson," +
            "\"snapshot\":{\"height\":$snapshotHeight,\"block_hash\":\"$snapshotHash\"}," +
            "\"updates\":[$updates],\"complete\":$complete,\"terminal\":$terminalJson,\"next_cursor\":$nextJson}}"
    }

    private fun sameBlock(
        oldest: TestTx,
        newest: TestTx,
    ): Pair<List<NameProofEntry>, AuthenticatedChainView> {
        val root = sha256d(oldest.txid + newest.txid)
        val entries =
            listOf(
                NameProofEntry(100, newest.raw, listOf(oldest.txid), 1),
                NameProofEntry(100, oldest.raw, listOf(newest.txid), 0),
            )
        return entries to chainAt(100, root)
    }

    private fun chainAt(
        tip: Int,
        merkleRoot: ByteArray,
    ): AuthenticatedChainView {
        val header = ByteArray(80).also { merkleRoot.copyInto(it, 36) }
        return AuthenticatedChainView(
            tipHeight = tip,
            bestBlockHash = "33".repeat(32),
            headers = mapOf(tip to AuthenticatedHeader(header)),
            maxCheckpoint = 0,
            checkpoint = TEST_CHECKPOINT,
            chainWork = "00".repeat(32),
        )
    }

    private data class TestTx(
        val raw: ByteArray,
        val txid: ByteArray,
        val txidHex: String,
    )

    private fun makeTx(
        op: Int = 0x52,
        value: String = "initial",
        previous: TestTx? = null,
    ): TestTx {
        val output = TestBytes()
        output.write(le(0x7100, 4))
        output.write(1)
        output.write(previous?.txid ?: ByteArray(32) { 0x11 })
        output.write(le(0, 4))
        output.write(0)
        output.write(le(0xfffffffe, 4))
        output.write(1)
        output.write(le(1_000_000, 8))
        val script = nameScript(op, identifier, value.encodeToByteArray())
        output.write(script.size)
        output.write(script)
        output.write(le(0, 4))
        val raw = output.toByteArray()
        val txid = sha256d(raw)
        return TestTx(raw, txid, txid.reversedArray().toHex())
    }

    private fun nameScript(
        op: Int,
        name: ByteArray,
        value: ByteArray,
    ): ByteArray {
        val output = TestBytes()
        output.write(op)
        output.write(name.size)
        output.write(name)
        if (op == 0x52) {
            output.write(20)
            output.write(ByteArray(20) { 0x52 })
        }
        output.write(value.size)
        output.write(value)
        output.write(if (op == 0x52) 0x6d else 0x75)
        return output.toByteArray()
    }

    private class TestBytes {
        private val bytes = mutableListOf<Byte>()

        fun write(value: Int) {
            bytes += value.toByte()
        }

        fun write(value: ByteArray) {
            bytes += value.toList()
        }

        fun toByteArray(): ByteArray = bytes.toByteArray()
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

        fun le(
            value: Long,
            bytes: Int,
        ): ByteArray = ByteArray(bytes) { index -> ((value ushr (index * 8)) and 0xff).toByte() }

        fun sha256d(value: ByteArray): ByteArray = sha256(sha256(value))

        fun ByteArray.toHex(): String {
            val digits = "0123456789abcdef"
            return joinToString("") { byte ->
                val value = byte.toInt() and 0xff
                "" + digits[value ushr 4] + digits[value and 15]
            }
        }
    }
}
