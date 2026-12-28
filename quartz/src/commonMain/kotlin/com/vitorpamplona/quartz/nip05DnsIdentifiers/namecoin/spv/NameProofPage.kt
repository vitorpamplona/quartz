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

data class NameProofPageSnapshot(
    val height: Int,
    val blockHash: String,
)

enum class NameProofTerminal(
    val wireValue: String,
) {
    HISTORY_END("history_end"),
    EXPIRED_GAP("expired_gap"),
    CHECKPOINT("checkpoint"),
    ;

    companion object {
        fun parse(value: String): NameProofTerminal = entries.firstOrNull { it.wireValue == value } ?: throw NameProofException("unknown name proof page terminal")
    }
}

data class NameProofPageFeatures(
    val defaultMaxEntries: Int,
    val hardMaxEntries: Int,
    val defaultMaxBytes: Int,
    val hardMaxBytes: Int,
    val maxCursorBytes: Int,
    val maxScanned: Int,
    val maxRows: Int,
) {
    /** Applies Quartz's client ceilings without increasing the server's advertised limits. */
    fun requestLimits(): NameProofPageRequestLimits {
        val maxCompactResultBytes =
            minOf(
                NameProofWire.MAX_PAGE_WIRE_BYTES - NameProofWire.JSON_RPC_ENVELOPE_RESERVE_BYTES,
                hardMaxBytes,
            )
        return NameProofPageRequestLimits(
            maxEntries = minOf(NameProofWire.MAX_PAGE_ENTRIES, hardMaxEntries),
            maxCompactResultBytes = maxCompactResultBytes,
            maxWireBytes = minOf(NameProofWire.MAX_PAGE_WIRE_BYTES, maxCompactResultBytes + NameProofWire.JSON_RPC_ENVELOPE_RESERVE_BYTES),
            maxCursorBytes = minOf(NameProofWire.MAX_CURSOR_BYTES, maxCursorBytes),
        )
    }
}

/** Budgets for both the request options and the corresponding response parser. */
data class NameProofPageRequestLimits(
    val maxEntries: Int,
    val maxCompactResultBytes: Int,
    val maxWireBytes: Int,
    val maxCursorBytes: Int,
)

data class NameProofPage(
    val scriptHash: String,
    val checkpointHeight: Int,
    val cursor: String?,
    val snapshot: NameProofPageSnapshot,
    val updates: List<NameProofEntry>,
    val complete: Boolean,
    val terminal: NameProofTerminal?,
    val nextCursor: String?,
    /** Compact JSON result size, excluding the JSON-RPC envelope and legal envelope whitespace. */
    val encodedBytes: Int,
    /** Actual received frame size supplied by the transport, including its delimiter when present. */
    val wireBytes: Int,
)

/** Transport-complete only: Merkle inclusion, transaction ordering and name linkage remain unverified. */
data class NameProofHistory(
    val entries: List<NameProofEntry>,
    val snapshot: NameProofPageSnapshot,
    val terminal: NameProofTerminal,
)

data class NameProofPaginationMetadata(
    val snapshot: NameProofPageSnapshot,
    val terminal: NameProofTerminal,
)

class NameProofRpcException(
    val code: Int,
    message: String,
) : Exception(message)

/**
 * Work shared by every attempt of one logical paginated fetch. A retry must use the same budget.
 * Response frames, accepted transactions, pages and bytes from a failed attempt are never refunded.
 */
class NameProofPageBudget(
    private val maxTotalEntries: Int = NameProofVerifier.MAX_PROOF_ENTRIES,
    private val maxTotalPages: Int = NameProofVerifier.MAX_PROOF_ENTRIES + 1,
    private val maxTotalBytes: Long = 16L * 1024 * 1024,
) {
    var pages = 0
        private set

    var entries = 0
        private set

    var bytes = 0L
        private set

    /** Charges a received page-response frame before JSON parsing or RPC error classification. */
    internal fun chargeResponse(wireBytes: Int) {
        if (pages >= maxTotalPages) throw NameProofException("name proof page budget exhausted")
        if (wireBytes <= 0 || wireBytes.toLong() > maxTotalBytes - bytes) {
            throw NameProofException("name proof aggregate byte budget exhausted")
        }
        pages++
        bytes += wireBytes
    }

    internal fun chargeEntries(count: Int) {
        if (count > maxTotalEntries - entries) {
            throw NameProofException("name proof aggregate entry budget exhausted")
        }
        entries += count
    }
}

/**
 * Mutable state for one socket-pinned page sequence. Never share an accumulator across calls,
 * connections or servers. A shared [NameProofPageBudget] is only for a fresh page-zero retry.
 */
class NameProofPageAccumulator(
    maxTotalEntries: Int = NameProofVerifier.MAX_PROOF_ENTRIES,
    maxTotalPages: Int = NameProofVerifier.MAX_PROOF_ENTRIES + 1,
    maxTotalBytes: Long = 16L * 1024 * 1024,
    sharedBudget: NameProofPageBudget? = null,
) {
    private val budget = sharedBudget ?: NameProofPageBudget(maxTotalEntries, maxTotalPages, maxTotalBytes)
    private val entries = mutableListOf<NameProofEntry>()
    private val transactionIds = mutableSetOf<String>()
    private val returnedCursors = mutableSetOf<String>()
    private var expectedCursor: String? = null
    private var previousHeight = Int.MAX_VALUE
    private var scriptHash: String? = null
    private var checkpointHeight: Int? = null
    private var snapshot: NameProofPageSnapshot? = null
    private var terminal: NameProofTerminal? = null
    private var complete = false
    private var pages = 0

    /** Accepted pages in this attempt only; received error frames do not disable first-page fallback. */
    val acceptedPages: Int
        get() = pages

    /** Returns true only for the terminal page. Any failure invalidates this page sequence. */
    fun accept(page: NameProofPage): Boolean {
        if (complete) throw NameProofException("name proof page accepted after terminal page")
        if (page.cursor != expectedCursor) throw NameProofException("name proof page cursor sequence mismatch")
        scriptHash?.let { if (page.scriptHash != it) throw NameProofException("name proof pages changed scripthash") }
        checkpointHeight?.let { if (page.checkpointHeight != it) throw NameProofException("name proof pages changed checkpoint") }
        val currentSnapshot = snapshot
        if (currentSnapshot != null && currentSnapshot != page.snapshot) {
            throw NameProofException("name proof pages changed snapshot")
        }
        if (page.nextCursor != null && (page.nextCursor == expectedCursor || page.nextCursor in returnedCursors)) {
            throw NameProofException("name proof cursor made no unused progress")
        }

        val pageTransactionIds = mutableSetOf<String>()
        var nextPreviousHeight = previousHeight
        val pageTransactionIdsInOrder = ArrayList<String>(page.updates.size)
        for (entry in page.updates) {
            if (entry.height > nextPreviousHeight) throw NameProofException("name proof aggregate heights increased")
            val transactionId = NameProofVerifier.transactionId(entry.rawTransaction)
            if (transactionId in transactionIds || !pageTransactionIds.add(transactionId)) {
                throw NameProofException("duplicate txid across name proof pages")
            }
            pageTransactionIdsInOrder += transactionId
            nextPreviousHeight = entry.height
        }

        val completedTerminal = if (page.complete) page.terminal ?: throw NameProofException("completed page has no terminal") else null
        if (page.complete && entries.isEmpty() && page.updates.isEmpty()) {
            if (pages != 0 || page.cursor != null || completedTerminal != NameProofTerminal.HISTORY_END) {
                throw NameProofException("empty aggregate is not first-page history_end")
            }
        }
        budget.chargeEntries(page.updates.size)

        pages++
        entries += page.updates
        transactionIds += pageTransactionIdsInOrder
        page.nextCursor?.let(returnedCursors::add)
        previousHeight = nextPreviousHeight
        scriptHash = page.scriptHash
        checkpointHeight = page.checkpointHeight
        snapshot = page.snapshot
        expectedCursor = page.nextCursor
        if (page.complete) {
            complete = true
            terminal = completedTerminal
        }
        return complete
    }

    fun history(): NameProofHistory {
        if (!complete) throw NameProofException("name proof pages ended without a terminal")
        return NameProofHistory(
            entries = entries.toList(),
            snapshot = snapshot ?: throw NameProofException("name proof history has no snapshot"),
            terminal = terminal ?: throw NameProofException("name proof history has no terminal"),
        )
    }
}
