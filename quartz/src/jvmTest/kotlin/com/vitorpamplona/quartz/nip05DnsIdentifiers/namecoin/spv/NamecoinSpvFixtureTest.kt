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
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NamecoinSpvFixtureTest {
    private val checkpoint = NamecoinCheckpoint.MAINNET
    private val scriptHash = "8767c03046b6a42f8f3bc264f76c82c5d2849248a00d546bc6b4b72e31d5ce79"

    @Test
    fun `parses and verifies thirteen real full AuxPoW headers`() {
        val headers = realHeaders()
        assertEquals(13, headers.size)
        assertEquals(checkpoint.blockHash, headers[10].blockHash)
        assertEquals("ab01c551e64130929049075cbbe9bf4fd466262d501db1c27932cb19d4a62368", headers[11].blockHash)
        assertEquals("3997341d057d8df898781f1c523994d6225629d562958ab53b6f163d0766fc36", headers[12].blockHash)
        headers.forEach { header ->
            assertTrue(header.serialized.size > 80)
            assertNotNull(header.auxPow)
            header.verifyProofOfWork()
        }
        assertTrue(headers.all { it.auxPow!!.coinbaseMerkleBranch.isNotEmpty() || it.auxPow.chainMerkleBranch.isNotEmpty() })
    }

    @Test
    fun `validates anchored chain and exact Core cumulative work`() {
        val chain = validatedChain(realHeaders().drop(11))
        assertEquals(856_802, chain.tipHeight)
        assertEquals("3997341d057d8df898781f1c523994d6225629d562958ab53b6f163d0766fc36", chain.bestBlockHash)
        assertEquals("0000000000000000000000000000000000000000d54eafbfdaf82aa263215ae6", chain.chainWork)
        assertEquals(856_790, chain.headers.minOf { it.key })
        assertEquals(13, chain.headers.size)
    }

    @Test
    fun `candidate comparison uses cumulative work rather than only height`() {
        val short = validatedChain(realHeaders().drop(11).take(1))
        val long = validatedChain(realHeaders().drop(11))
        assertTrue(long.hasMoreWorkThan(short))
        assertEquals(long, ValidatedNamecoinChain.selectBest(listOf(short, long)))
        assertEquals(short, ValidatedNamecoinChain.selectBest(listOf(short, short)))
    }

    @Test
    fun `rejects post anchor prevhash mutation`() {
        val mutated = mutateSerialized(realHeaders()[11], 10)
        assertFailsWith<NamecoinSpvException> { validatedChain(listOf(mutated)) }
    }

    @Test
    fun `rejects non retarget nBits mutation`() {
        val mutated = mutateSerialized(realHeaders()[11], 72)
        val error = assertFailsWith<NamecoinSpvException> { validatedChain(listOf(mutated)) }
        assertTrue(error.message!!.contains("nBits"))
    }

    @Test
    fun `rejects pre checkpoint linkage mutation`() {
        val headers = realHeaders()
        val ancestors = headers.subList(0, 10).toMutableList()
        ancestors[9] = mutateSerialized(ancestors[9], 10)
        assertFailsWith<NamecoinSpvException> {
            NamecoinChainValidator.validate(ancestors, headers[10], emptyList(), nowEpochSeconds = 1_800_000_000)
        }
    }

    @Test
    fun `rejects anchor pin mutation`() {
        val headers = realHeaders()
        val anchor = mutateSerialized(headers[10], 68)
        assertFailsWith<NamecoinSpvException> {
            NamecoinChainValidator.validate(headers.subList(0, 10), anchor, emptyList(), nowEpochSeconds = 1_800_000_000)
        }
    }

    @Test
    fun `rejects stale post anchor timestamp`() {
        val mutated = withTimestamp(realHeaders()[11], 0)
        val error = assertFailsWith<NamecoinSpvException> { validatedChain(listOf(mutated)) }
        assertTrue(error.message!!.contains("timestamp"))
    }

    @Test
    fun `rejects excessive future post anchor timestamp`() {
        val mutated = withTimestamp(realHeaders()[11], 1_800_007_201)
        val error = assertFailsWith<NamecoinSpvException> { validatedChain(listOf(mutated)) }
        assertTrue(error.message!!.contains("future"))
    }

    @Test
    fun `rejects child AuxPoW commitment mutation`() {
        val mutated = mutateSerialized(realHeaders()[11], 79)
        assertFailsWith<NamecoinSpvException> { validatedChain(listOf(mutated)) }
    }

    @Test
    fun `rejects parent proof of work mutation`() {
        val header = realHeaders()[11]
        val aux = header.auxPow!!
        val parent = aux.parentHeader.pure80.copyOf()
        parent[79] = (parent[79].toInt() xor 1).toByte()
        val changed =
            header.withAux(
                NamecoinAuxPow(
                    aux.coinbaseTransaction,
                    aux.coinbaseMerkleBranch,
                    aux.chainMerkleBranch,
                    aux.chainIndex,
                    NamecoinHeader.fromPure80(parent),
                    aux.coinbase,
                ),
            )
        assertFailsWith<NamecoinSpvException> { changed.verifyProofOfWork() }
    }

    @Test
    fun `accepts nonzero legacy parent coinbase index like Core`() {
        val header = realHeaders()[11]
        val aux = header.auxPow!!
        val branchCountBytes = 1 // This real branch has a one-byte CompactSize count.
        assertTrue(aux.coinbaseMerkleBranch.size < 0xfd)
        val parentIndexOffset =
            80 + aux.coinbaseTransaction.size + 32 + branchCountBytes + aux.coinbaseMerkleBranch.size * 32
        val raw = header.serialized.copyOf()
        assertEquals(0, raw[parentIndexOffset].toInt())
        raw[parentIndexOffset] = 1
        NamecoinHeader.parse(raw).verifyProofOfWork()
    }

    @Test
    fun `rejects parent coinbase commitment mutation`() {
        val header = realHeaders()[11]
        val raw = header.serialized.copyOf()
        val magic = indexOf(raw, byteArrayOf(0xfa.toByte(), 0xbe.toByte(), 0x6d, 0x6d))
        assertTrue(magic >= 0)
        raw[magic + 4] = (raw[magic + 4].toInt() xor 1).toByte()
        assertFailsWith<NamecoinSpvException> { NamecoinHeader.parse(raw).verifyProofOfWork() }
    }

    @Test
    fun `rejects AuxPoW chain index mutation`() {
        val header = realHeaders()[11]
        val aux = header.auxPow!!
        val changed =
            header.withAux(
                NamecoinAuxPow(
                    aux.coinbaseTransaction,
                    aux.coinbaseMerkleBranch,
                    aux.chainMerkleBranch,
                    aux.chainIndex + 1,
                    aux.parentHeader,
                    aux.coinbase,
                ),
            )
        assertFailsWith<NamecoinSpvException> { changed.verifyProofOfWork() }
    }

    @Test
    fun `verifies real historical domob transaction and checkpoint branch`() {
        val entry = realProofEntry()
        assertEquals(846_317, entry.height)
        assertEquals(20, entry.checkpointHeaderBranch!!.size)
        assertEquals(scriptHash, NameProofWire.scriptHash("d/domob".encodeToByteArray()))
        val verified = NameProofVerifier.verify("d/domob".encodeToByteArray(), listOf(entry), validatedChain(realHeaders().drop(11)).asAuthenticatedChainView())
        assertEquals("30eaf0ede954202273fa0f3b48bbbcb1c17afcba648044c2ce03637af110a9e9", verified.txid)
        assertEquals(846_317, verified.height)
        assertEquals(1, verified.nameVout)
        assertEquals("{\"import\":\"dd/domob\"}", verified.value.decodeToString())
        assertEquals(1_000_000, verified.amount)
        assertEquals(25_515, verified.expiresIn)
    }

    @Test
    fun `verifies real checkpoint terminated page against selected chain`() {
        val entry = realProofEntry()
        val chain = proofChainView()
        val height = entry.height
        val transaction = entry.rawTransaction.toSpvHex()
        val branch = entry.merkleBranch.joinToString(",") { "\"" + it.reversedArray().toSpvHex() + "\"" }
        val position = entry.merklePosition
        val checkpointHeader = entry.checkpointHeader!!.toSpvHex()
        val checkpointBranch = entry.checkpointHeaderBranch!!.joinToString(",") { "\"" + it.toSpvHex() + "\"" }
        val checkpointRoot = entry.checkpointHeaderRoot!!.toSpvHex()
        val checkpointHeight = checkpoint.height
        val snapshotHeight = chain.tipHeight
        val snapshotHash = chain.bestBlockHash
        val raw =
            """{"jsonrpc":"2.0","id":3,"result":{"version":1,"scripthash":"$scriptHash","cp_height":$checkpointHeight,"cursor":null,"snapshot":{"height":$snapshotHeight,"block_hash":"$snapshotHash"},"updates":[{"height":$height,"tx":"$transaction","tx_merkle":{"merkle":[$branch],"pos":$position},"header":{"header":"$checkpointHeader","branch":[$checkpointBranch],"root":"$checkpointRoot"}}],"complete":true,"terminal":"checkpoint","next_cursor":null}}"""
        val budget = NameProofPageBudget()
        val page =
            NameProofWire.parsePageResponse(
                raw = raw,
                expectedId = 3,
                requestedScriptHash = scriptHash,
                checkpointHeight = checkpoint.height,
                cursor = null,
                maxEntries = 1,
                maxBytes = raw.encodeToByteArray().size,
                maxWireBytes = raw.encodeToByteArray().size + 1,
                maxCursorBytes = NameProofWire.MAX_CURSOR_BYTES,
                wireBytes = raw.encodeToByteArray().size + 1,
                budget = budget,
            )
        val accumulator = NameProofPageAccumulator(sharedBudget = budget)
        assertTrue(accumulator.accept(page))
        val history = accumulator.history()
        assertEquals(NameProofTerminal.CHECKPOINT, history.terminal)

        val verified = NameProofVerifier.verify("d/domob".encodeToByteArray(), history, chain)

        assertEquals("30eaf0ede954202273fa0f3b48bbbcb1c17afcba648044c2ce03637af110a9e9", verified.txid)
        assertEquals(846_317, verified.height)
        assertEquals(25_515, verified.expiresIn)
    }

    @Test
    fun `rejects wrong returned checkpoint root`() {
        val entry = realProofEntry()
        val root = entry.checkpointHeaderRoot!!.copyOf()
        root[0] = (root[0].toInt() xor 1).toByte()
        assertFailsWith<NameProofException> {
            NameProofVerifier.verify("d/domob".encodeToByteArray(), listOf(entry.copy(checkpointHeaderRoot = root)), proofChainView())
        }
    }

    @Test
    fun `rejects tampered checkpoint header branch`() {
        val entry = realProofEntry()
        val branch = entry.checkpointHeaderBranch!!.map { it.copyOf() }
        branch[0][0] = (branch[0][0].toInt() xor 1).toByte()
        assertFailsWith<NameProofException> {
            NameProofVerifier.verify("d/domob".encodeToByteArray(), listOf(entry.copy(checkpointHeaderBranch = branch)), proofChainView())
        }
    }

    @Test
    fun `post checkpoint entry cannot substitute checkpoint evidence for authenticated map`() {
        val entry = realProofEntry().copy(height = 856_801)
        val chain = proofChainView().copy(headers = emptyMap())
        val error =
            assertFailsWith<NameProofException> {
                NameProofVerifier.verify("d/domob".encodeToByteArray(), listOf(entry), chain)
            }
        assertTrue(error.message!!.contains("post-checkpoint"))
    }

    @Test
    fun `wire rejects truncated concatenated headers`() {
        val raw = mutateHeaderHex(resource("headers-856790-856802.json")) { it.dropLast(2) }
        assertFailsWith<NameProofException> { NameProofWire.parseHeadersResponse(raw, expectedId = 2, expectedCount = 13) }
    }

    @Test
    fun `wire rejects trailing bytes and wrong declared count`() {
        val trailing = mutateHeaderHex(resource("headers-856790-856802.json")) { it + "00" }
        assertFailsWith<NameProofException> { NameProofWire.parseHeadersResponse(trailing, expectedId = 2, expectedCount = 13) }
        val wrongCount = resource("headers-856790-856802.json").replace("\"count\":13", "\"count\":12")
        assertFailsWith<NameProofException> { NameProofWire.parseHeadersResponse(wrongCount, expectedId = 2, expectedCount = 12) }
    }

    @Test
    fun `wire rejects duplicate keys before JsonObject collapses them`() {
        val raw = resource("domob-proof.json").dropLast(1) + ",\"id\":4}"
        assertFailsWith<NameProofException> { NameProofWire.parseProofResponse(raw, 4, scriptHash) }
    }

    private fun realHeaders(): List<NamecoinHeader> = NameProofWire.parseHeadersResponse(resource("headers-856790-856802.json"), expectedId = 2, expectedCount = 13)

    private fun realProofEntry(): NameProofEntry = NameProofWire.parseProofResponse(resource("domob-proof.json"), expectedId = 4, requestedScriptHash = scriptHash).single()

    private fun validatedChain(post: List<NamecoinHeader>): ValidatedNamecoinChain {
        val headers = realHeaders()
        return NamecoinChainValidator.validate(
            preCheckpointHeaders = headers.subList(0, 10),
            anchorHeader = headers[10],
            postCheckpointHeaders = post,
            nowEpochSeconds = 1_800_000_000,
        )
    }

    private fun proofChainView(): AuthenticatedChainView = validatedChain(realHeaders().drop(11)).asAuthenticatedChainView()

    private fun mutateSerialized(
        header: NamecoinHeader,
        offset: Int,
    ): NamecoinHeader {
        val raw = header.serialized.copyOf()
        raw[offset] = (raw[offset].toInt() xor 1).toByte()
        return NamecoinHeader.parse(raw)
    }

    private fun withTimestamp(
        header: NamecoinHeader,
        timestamp: Long,
    ): NamecoinHeader {
        val raw = header.serialized.copyOf()
        repeat(4) { index -> raw[68 + index] = (timestamp ushr (index * 8)).toByte() }
        return NamecoinHeader.parse(raw)
    }

    private fun NamecoinHeader.withAux(aux: NamecoinAuxPow): NamecoinHeader = NamecoinHeader(serialized, pure80, version, previousBlockHash, merkleRoot, timestamp, bits, nonce, aux, completeSerialization)

    private fun resource(name: String): String = requireNotNull(javaClass.getResource("/namecoin-spv/$name")) { "missing fixture $name" }.readText()

    private fun mutateHeaderHex(
        raw: String,
        mutate: (String) -> String,
    ): String {
        val marker = "\"hex\":\""
        val start = raw.indexOf(marker) + marker.length
        val end = raw.indexOf('"', start)
        assertTrue(start >= marker.length && end > start)
        return raw.replaceRange(start, end, mutate(raw.substring(start, end)))
    }

    private fun indexOf(
        raw: ByteArray,
        needle: ByteArray,
    ): Int {
        for (start in 0..raw.size - needle.size) {
            if (needle.indices.all { raw[start + it] == needle[it] }) return start
        }
        return -1
    }
}
