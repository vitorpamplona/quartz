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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NameProofPageWireTest {
    @Test
    fun validatesNamespacedCapabilityWithoutProtocol144Gate() {
        assertEquals("1.4.3", NameProofWire.parseNegotiatedVersionResponse(versionResponse("1.4.3"), 1))
        assertEquals("1.4.4", NameProofWire.parseNegotiatedVersionResponse(versionResponse("1.4.4"), 1))
        assertEquals("1.5.0", NameProofWire.parseNegotiatedVersionResponse(versionResponse("1.5.0"), 1))
        assertFailsWith<NameProofException> { NameProofWire.parseNegotiatedVersionResponse(versionResponse("1.4.2"), 1) }
        assertFailsWith<NameProofException> { NameProofWire.parseNegotiatedVersionResponse(versionResponse("1.4.03"), 1) }
        assertFailsWith<NameProofException> { NameProofWire.parseVersionResponse(versionResponse("1.4.4"), 1) }

        assertNull(NameProofWire.parseFeaturesResponse("""{"id":2,"result":{"genesis_hash":"00"}}""", 2))
        val parsed = NameProofWire.parseFeaturesResponse(featuresResponse(), 2)
        assertEquals(100, parsed?.hardMaxEntries)
        assertEquals(2_048, parsed?.maxCursorBytes)
        val invalid =
            listOf(
                """"version":2""",
                """"cursor_version":true""",
                """"hard_max_entries":101""",
                """"default_max_entries":21,"hard_max_entries":20""",
                """"default_max_entries":20,"hard_max_entries":100,"default_max_bytes":4,"hard_max_bytes":3""",
            )
        invalid.forEach { capability ->
            val fields =
                if (capability.contains("default_max_entries") || capability.contains("default_max_bytes")) {
                    capability
                } else {
                    "$DEFAULT_CAPABILITY,$capability"
                }
            assertFailsWith<NameProofException>(capability) {
                NameProofWire.parseFeaturesResponse(featuresResponse(fields), 2)
            }
        }
        assertFailsWith<NameProofException> {
            NameProofWire.parseFeaturesResponse(featuresResponse("$DEFAULT_CAPABILITY,\"unknown\":1"), 2)
        }
    }

    @Test
    fun aggregates101UpdatesAcrossStrictPageBoundaries() {
        val firstUpdates = (1_000 downTo 901).map { entry(it, transaction(it)) }
        val secondUpdates = listOf(entry(900, transaction(900)))
        val first = parsePage(pageResponse(firstUpdates, complete = false, terminal = null, nextCursor = "next"))
        val second =
            parsePage(
                pageResponse(secondUpdates, complete = true, terminal = "history_end", nextCursor = null, cursor = "next", id = 3),
                cursor = "next",
                expectedId = 3,
            )
        val accumulator = NameProofPageAccumulator()

        assertTrue(!accumulator.accept(first))
        assertTrue(accumulator.accept(second))
        val history = accumulator.history()
        assertEquals(101, history.entries.size)
        assertEquals(NameProofTerminal.HISTORY_END, history.terminal)
        assertEquals(1_000, history.entries.first().height)
        assertEquals(900, history.entries.last().height)
    }

    @Test
    fun acceptsSameBlockWireOrderButRejectsDuplicateTransactions() {
        val sameBlock = listOf(entry(100, transaction(1)), entry(100, transaction(2)))
        val page = parsePage(pageResponse(sameBlock))
        assertEquals(listOf(100, 100), page.updates.map(NameProofEntry::height))

        assertFailsWith<NameProofException> {
            parsePage(pageResponse(listOf(entry(100, transaction(1)), entry(100, transaction(1)))))
        }
        val first = parsePage(pageResponse(listOf(entry(100, transaction(1))), complete = false, terminal = null, nextCursor = "next"))
        val duplicate =
            parsePage(
                pageResponse(listOf(entry(100, transaction(1))), cursor = "next", id = 3),
                cursor = "next",
                expectedId = 3,
            )
        val accumulator = NameProofPageAccumulator()
        accumulator.accept(first)
        assertFailsWith<NameProofException> { accumulator.accept(duplicate) }
    }

    @Test
    fun rejectsMalformedFieldsCursorsAndTerminalShapes() {
        val validEntry = entry(100, transaction(1))
        val malformed =
            listOf(
                pageResponse(listOf(validEntry)).replace("\"complete\":true", "\"complete\":true,\"unknown\":0"),
                pageResponse(listOf(validEntry)).replace("\"height\":100", "\"height\":true"),
                pageResponse(listOf(validEntry)).replace("\"block_hash\":\"$SNAPSHOT_HASH\"", "\"block_hash\":\"$SNAPSHOT_HASH\",\"block_hash\":\"$SNAPSHOT_HASH\""),
                pageResponse(listOf(validEntry), cursor = "wrong"),
                pageResponse(emptyList(), cursor = "used", terminal = "history_end"),
                pageResponse(emptyList(), terminal = "expired_gap"),
                pageResponse(emptyList(), complete = false, terminal = null, nextCursor = "next"),
                pageResponse(listOf(validEntry), nextCursor = "next"),
                pageResponse(listOf(validEntry), terminal = "unknown"),
                pageResponse(listOf(validEntry), terminal = "checkpoint"),
            )
        malformed.forEach { raw ->
            assertFailsWith<NameProofException>(raw.take(160)) { parsePage(raw, cursor = if ("\"cursor\":\"used\"" in raw) "used" else null) }
        }
        assertFailsWith<NameProofException> {
            parsePage(pageResponse(listOf(validEntry)).replace("\"cp_height\":0", "\"cp_height\":101"))
        }
        val longCursor = "é".repeat(2_049)
        assertFailsWith<NameProofException> {
            parsePage(pageResponse(listOf(validEntry), cursor = longCursor), cursor = longCursor)
        }
    }

    @Test
    fun enforcesExactPageAndAggregateBudgets() {
        val raw = pageResponse(listOf(entry(100, transaction(1))))
        val wireBytes = raw.encodeToByteArray().size + 1
        val bodyBytes = compactResultBytes(raw)
        assertEquals(wireBytes, parsePage(raw, maxBytes = bodyBytes, maxWireBytes = wireBytes, wireBytes = wireBytes).wireBytes)
        assertFailsWith<NameProofException> {
            parsePage(raw, maxBytes = bodyBytes - 1, maxWireBytes = wireBytes, wireBytes = wireBytes)
        }
        assertFailsWith<NameProofException> {
            parsePage(raw, maxBytes = bodyBytes, maxWireBytes = wireBytes - 1, wireBytes = wireBytes)
        }

        val firstRaw = pageResponse(listOf(entry(100, transaction(1))), complete = false, terminal = null, nextCursor = "next")
        val secondRaw = pageResponse(listOf(entry(99, transaction(2))), cursor = "next", id = 3)
        val probeBudget = NameProofPageBudget()
        val probeFirst = parsePage(firstRaw, budget = probeBudget)
        val probeSecond = parsePage(secondRaw, cursor = "next", expectedId = 3, budget = probeBudget)

        val exactBudget = NameProofPageBudget(maxTotalBytes = probeFirst.wireBytes.toLong() + probeSecond.wireBytes)
        val exactBytes = NameProofPageAccumulator(sharedBudget = exactBudget)
        exactBytes.accept(parsePage(firstRaw, budget = exactBudget))
        exactBytes.accept(parsePage(secondRaw, cursor = "next", expectedId = 3, budget = exactBudget))
        assertEquals(2, exactBytes.history().entries.size)

        val shortBudget = NameProofPageBudget(maxTotalBytes = probeFirst.wireBytes.toLong() + probeSecond.wireBytes - 1)
        val shortBytes = NameProofPageAccumulator(sharedBudget = shortBudget)
        shortBytes.accept(parsePage(firstRaw, budget = shortBudget))
        assertFailsWith<NameProofException> { parsePage(secondRaw, cursor = "next", expectedId = 3, budget = shortBudget) }

        val oneEntryBudget = NameProofPageBudget(maxTotalEntries = 1)
        val oneEntry = NameProofPageAccumulator(sharedBudget = oneEntryBudget)
        assertFailsWith<NameProofException> {
            oneEntry.accept(parsePage(pageResponse(listOf(entry(100, transaction(1)), entry(99, transaction(2)))), budget = oneEntryBudget))
        }
        val onePageBudget = NameProofPageBudget(maxTotalPages = 1)
        val onePage = NameProofPageAccumulator(sharedBudget = onePageBudget)
        onePage.accept(parsePage(firstRaw, budget = onePageBudget))
        assertFailsWith<NameProofException> { parsePage(secondRaw, cursor = "next", expectedId = 3, budget = onePageBudget) }
    }

    @Test
    fun acceptsExactCompactBodyWithNonzeroEnvelopeAndChargesFrameOnce() {
        val raw = pageResponse(listOf(entry(100, transaction(1))))
        val bodyBytes = compactResultBytes(raw)
        val wireBytes = raw.encodeToByteArray().size + 1
        assertTrue(wireBytes > bodyBytes)

        val exactBudget = NameProofPageBudget(maxTotalBytes = wireBytes.toLong())
        val page = parsePage(raw, maxBytes = bodyBytes, maxWireBytes = wireBytes, budget = exactBudget)
        assertEquals(bodyBytes, page.encodedBytes)
        assertEquals(wireBytes, page.wireBytes)
        val exact = NameProofPageAccumulator(sharedBudget = exactBudget)
        assertTrue(exact.accept(page))
        assertEquals(wireBytes.toLong(), exactBudget.bytes)
        val shortBudget = NameProofPageBudget(maxTotalBytes = wireBytes.toLong() - 1)
        assertFailsWith<NameProofException> {
            parsePage(raw, maxBytes = bodyBytes, maxWireBytes = wireBytes, budget = shortBudget)
        }
    }

    @Test
    fun acceptsLegalWhitespaceAtExactFrameBoundaryAndRejectsIndependentWireOverflow() {
        val raw = pageResponse(listOf(entry(100, transaction(1))))
        val bodyBytes = compactResultBytes(raw)
        val padded = " ".repeat(512) + raw + "\t".repeat(512)
        val wireBytes = padded.encodeToByteArray().size + 1

        val page = parsePage(padded, maxBytes = bodyBytes, maxWireBytes = wireBytes)
        assertEquals(bodyBytes, page.encodedBytes)
        assertEquals(wireBytes, page.wireBytes)
        assertFailsWith<NameProofException> {
            parsePage(padded, maxBytes = bodyBytes, maxWireBytes = wireBytes - 1)
        }
    }

    @Test
    fun exposesNumericMethodNotFoundAndApplicationErrors() {
        for (code in listOf(-32601, -32040, -32041, -32042, -32043, -32044)) {
            val error =
                assertFailsWith<NameProofRpcException> {
                    parsePage("""{"jsonrpc":"2.0","id":2,"error":{"code":$code,"message":"different text"}}""")
                }
            assertEquals(code, error.code)
        }
        assertFailsWith<NameProofException> {
            parsePage("""{"jsonrpc":"2.0","id":2,"error":{"code":true,"message":"bad"}}""")
        }
    }

    @Test
    fun rejectsMixedResultAndErrorButKeepsNullErrorCompatibility() {
        val raw = pageResponse(listOf(entry(100, transaction(1))))
        for (code in listOf(-32601, -32041, -32042)) {
            val mixed = raw.dropLast(1) + ""","error":{"code":$code,"message":"mixed"}}"""
            val failure = assertFailsWith<NameProofException> { parsePage(mixed) }
            assertTrue(failure.message?.contains("both result and error") == true)
            val nullMixed = """{"jsonrpc":"2.0","id":2,"result":null,"error":{"code":$code,"message":"mixed"}}"""
            val nullFailure = assertFailsWith<NameProofException> { parsePage(nullMixed) }
            assertTrue(nullFailure.message?.contains("both result and error") == true)
        }

        val nullError = raw.dropLast(1) + ""","error":null}"""
        assertEquals(1, parsePage(nullError).updates.size)
    }

    @Test
    fun rejectsOversizedRpcErrorsBeforeFallbackOrRetryClassification() {
        for (code in listOf(-32601, -32041, -32042)) {
            val raw = """{"jsonrpc":"2.0","id":2,"error":{"code":$code,"message":"oversized"}}"""
            val failure = assertFailsWith<NameProofException> { parsePage(raw, maxWireBytes = 1) }
            assertTrue(failure.message?.contains("byte budget") == true)
        }
    }

    @Test
    fun chargesErrorOnlyAttemptWithoutCountingAnAcceptedPage() {
        val errorRaw = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"missing"}}"""
        val pageRaw = pageResponse(listOf(entry(100, transaction(1))))
        val errorBytes = errorRaw.encodeToByteArray().size + 1
        val pageBytes = pageRaw.encodeToByteArray().size + 1
        val budget = NameProofPageBudget(maxTotalPages = 2, maxTotalBytes = (errorBytes + pageBytes).toLong())
        val firstAttempt = NameProofPageAccumulator(sharedBudget = budget)

        assertFailsWith<NameProofRpcException> { parsePage(errorRaw, budget = budget) }
        assertEquals(0, firstAttempt.acceptedPages)
        assertEquals(1, budget.pages)
        assertEquals(errorBytes.toLong(), budget.bytes)

        val retry = NameProofPageAccumulator(sharedBudget = budget)
        assertTrue(retry.accept(parsePage(pageRaw, budget = budget)))
        assertEquals(1, retry.acceptedPages)
        assertEquals(2, budget.pages)
        assertEquals((errorBytes + pageBytes).toLong(), budget.bytes)

        val shortBudget = NameProofPageBudget(maxTotalBytes = (errorBytes + pageBytes - 1).toLong())
        assertFailsWith<NameProofRpcException> { parsePage(errorRaw, budget = shortBudget) }
        assertFailsWith<NameProofException> { parsePage(pageRaw, budget = shortBudget) }
    }

    @Test
    fun retainsAcceptedAndFailedAttemptWorkAcrossSnapshotRetry() {
        val firstRaw = pageResponse(listOf(entry(100, transaction(1))), complete = false, terminal = null, nextCursor = "next")
        val errorRaw = """{"jsonrpc":"2.0","id":3,"error":{"code":-32041,"message":"reorg"}}"""
        val retryRaw = pageResponse(listOf(entry(100, transaction(1))))
        val totalBytes = listOf(firstRaw, errorRaw, retryRaw).sumOf { it.encodeToByteArray().size + 1 }
        val budget = NameProofPageBudget(maxTotalPages = 3, maxTotalBytes = totalBytes.toLong())
        val firstAttempt = NameProofPageAccumulator(sharedBudget = budget)

        assertTrue(!firstAttempt.accept(parsePage(firstRaw, budget = budget)))
        assertFailsWith<NameProofRpcException> { parsePage(errorRaw, cursor = "next", expectedId = 3, budget = budget) }
        assertEquals(1, firstAttempt.acceptedPages)
        assertEquals(2, budget.pages)

        val retry = NameProofPageAccumulator(sharedBudget = budget)
        assertEquals(0, retry.acceptedPages)
        assertTrue(retry.accept(parsePage(retryRaw, budget = budget)))
        assertEquals(1, retry.acceptedPages)
        assertEquals(3, budget.pages)
        assertEquals(totalBytes.toLong(), budget.bytes)
    }

    @Test
    fun distinguishesEmptyAbsenceFromContinuationExpiredGap() {
        val emptyAccumulator = NameProofPageAccumulator()
        assertTrue(emptyAccumulator.accept(parsePage(pageResponse(emptyList()))))
        assertTrue(emptyAccumulator.history().entries.isEmpty())

        val first = parsePage(pageResponse(listOf(entry(100, transaction(1))), complete = false, terminal = null, nextCursor = "next"))
        val expired =
            parsePage(
                pageResponse(emptyList(), cursor = "next", terminal = "expired_gap", id = 3),
                cursor = "next",
                expectedId = 3,
            )
        val accumulator = NameProofPageAccumulator()
        assertTrue(!accumulator.accept(first))
        assertTrue(accumulator.accept(expired))
        assertEquals(1, accumulator.history().entries.size)
        assertEquals(NameProofTerminal.EXPIRED_GAP, accumulator.history().terminal)
    }

    @Test
    fun derivesClientLimitsWithoutExceedingServerCeilings() {
        val features = NameProofWire.parseFeaturesResponse(featuresResponse(), 2)!!
        assertEquals(
            NameProofPageRequestLimits(
                maxEntries = 100,
                maxCompactResultBytes = 9_998_976,
                maxWireBytes = 10_000_000,
                maxCursorBytes = 2_048,
            ),
            features.requestLimits(),
        )
    }

    @Test
    fun acceptsCheckpointTerminalOnlyWithCheckpointEvidence() {
        val header = "00".repeat(80)
        val root = "00".repeat(32)
        val checkpointEntry =
            entry(100, transaction(1)).dropLast(1) +
                ",\"header\":{\"header\":\"$header\",\"branch\":[],\"root\":\"$root\"}}"
        val page = parsePage(pageResponse(listOf(checkpointEntry), terminal = "checkpoint"))
        assertEquals(NameProofTerminal.CHECKPOINT, page.terminal)
        assertEquals(
            80,
            page.updates
                .single()
                .checkpointHeader
                ?.size,
        )
    }

    @Test
    fun rejectsUnderreportedWireFrameAndMonolithicMixedResponses() {
        val raw = pageResponse(listOf(entry(100, transaction(1))))
        assertFailsWith<NameProofException> { parsePage(raw, wireBytes = 1) }
        for (code in listOf(-32601, -32041, -32042)) {
            assertFailsWith<NameProofException> {
                NameProofWire.parseProofResponse(
                    """{"id":2,"result":{"$SCRIPT_HASH":[]},"error":{"code":$code,"message":"mixed"}}""",
                    2,
                    SCRIPT_HASH,
                )
            }
        }
    }

    @Test
    fun accumulatorRejectsCyclesAndCrossPageIdentityChanges() {
        val first = parsePage(pageResponse(listOf(entry(100, transaction(1))), complete = false, terminal = null, nextCursor = "a"))
        val second = parsePage(pageResponse(listOf(entry(99, transaction(2))), cursor = "a", id = 3), cursor = "a", expectedId = 3)

        val cycle = NameProofPageAccumulator()
        cycle.accept(first)
        assertFailsWith<NameProofException> { cycle.accept(second.copy(complete = false, terminal = null, nextCursor = "a")) }

        val changedCheckpoint = NameProofPageAccumulator()
        changedCheckpoint.accept(first)
        assertFailsWith<NameProofException> { changedCheckpoint.accept(second.copy(checkpointHeight = 1)) }

        val changedSnapshot = NameProofPageAccumulator()
        changedSnapshot.accept(first)
        assertFailsWith<NameProofException> {
            changedSnapshot.accept(second.copy(snapshot = second.snapshot.copy(height = second.snapshot.height - 1)))
        }
    }

    @Test
    fun legacyEnvelopeStillRejectsEqualHeights() {
        val entries = listOf(entry(100, transaction(1)), entry(100, transaction(2))).joinToString(",")
        assertFailsWith<NameProofException> {
            NameProofWire.parseProofResponse("""{"id":2,"result":{"$SCRIPT_HASH":[$entries]}}""", 2, SCRIPT_HASH)
        }
    }

    private fun parsePage(
        raw: String,
        cursor: String? = null,
        expectedId: Int = 2,
        maxBytes: Int = 1_000_000,
        maxWireBytes: Int = 1_000_000,
        wireBytes: Int = raw.encodeToByteArray().size + 1,
        budget: NameProofPageBudget = NameProofPageBudget(),
    ): NameProofPage =
        NameProofWire.parsePageResponse(
            raw = raw,
            expectedId = expectedId,
            requestedScriptHash = SCRIPT_HASH,
            checkpointHeight = 0,
            cursor = cursor,
            maxEntries = 100,
            maxBytes = maxBytes,
            maxWireBytes = maxWireBytes,
            maxCursorBytes = NameProofWire.MAX_CURSOR_BYTES,
            wireBytes = wireBytes,
            budget = budget,
        )

    private fun compactResultBytes(raw: String): Int =
        Json
            .parseToJsonElement(raw)
            .jsonObject
            .getValue("result")
            .toString()
            .encodeToByteArray()
            .size

    private fun versionResponse(version: String): String = """{"id":1,"result":["ElectrumX","$version"]}"""

    private fun featuresResponse(capability: String = DEFAULT_CAPABILITY): String = """{"id":2,"result":{"genesis_hash":"00","namecoin_name_value_proof_page":{$capability}}}"""

    private fun pageResponse(
        updates: List<String>,
        complete: Boolean = true,
        terminal: String? = "history_end",
        nextCursor: String? = null,
        cursor: String? = null,
        id: Int = 2,
    ): String {
        val terminalJson = terminal?.let { "\"$it\"" } ?: "null"
        val nextJson = nextCursor?.let { "\"$it\"" } ?: "null"
        val cursorJson = cursor?.let { "\"$it\"" } ?: "null"
        return """{"jsonrpc":"2.0","id":$id,"result":{"version":1,"scripthash":"$SCRIPT_HASH","cp_height":0,"cursor":$cursorJson,"snapshot":{"height":1000,"block_hash":"$SNAPSHOT_HASH"},"updates":[${updates.joinToString(",")}],"complete":$complete,"terminal":$terminalJson,"next_cursor":$nextJson}}"""
    }

    private fun entry(
        height: Int,
        rawTransaction: String,
    ): String = """{"height":$height,"tx":"$rawTransaction","tx_merkle":{"merkle":[],"pos":0}}"""

    private fun transaction(lockTime: Int): String =
        GOLDEN_TRANSACTION.dropLast(8) +
            (0 until 4).joinToString("") { index ->
                ((lockTime ushr (index * 8)) and 0xff).toString(16).padStart(2, '0')
            }

    private companion object {
        val SCRIPT_HASH = "00".repeat(32)
        val SNAPSHOT_HASH = "33".repeat(32)
        const val DEFAULT_CAPABILITY =
            """"version":1,"cursor_version":1,"default_max_entries":20,"hard_max_entries":100,"default_max_bytes":4000000,"hard_max_bytes":9998976,"max_cursor_bytes":2048,"max_scanned":1024,"max_rows":128"""
        const val GOLDEN_TRANSACTION =
            "007100000111111111111111111111111111111111111111111111111111111111111111110000000000feffffff0140420f0000000000435209642f6578616d706c6514525252525252525252525252525252525252525207696e697469616c6d6d76a914000000000000000000000000000000000000000088ac00000000"
    }
}
