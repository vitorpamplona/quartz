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

class NameProofException(
    message: String,
) : Exception(message)

data class NameProofEntry(
    val height: Int,
    val rawTransaction: ByteArray,
    /** Internal hash order, already reversed from Electrum display-order wire items. */
    val merkleBranch: List<ByteArray>,
    val merklePosition: Int,
    val checkpointHeader: ByteArray? = null,
    /** Electrum display-order items; the checkpoint walk reverses each exactly once. */
    val checkpointHeaderBranch: List<ByteArray>? = null,
    /** Electrum display-order root, compared to the display-order checkpoint pin. */
    val checkpointHeaderRoot: ByteArray? = null,
)

data class VerifiedNameProof(
    val txid: String,
    val height: Int,
    val nameVout: Int,
    val name: ByteArray,
    val value: ByteArray,
    val amount: Long,
    val expiresIn: Int,
)

/**
 * Verifies transaction inclusion, name-operation semantics and update linkage.
 *
 * This does not prove latest-ness or nonexistence. An Electrum server can withhold a later
 * NAME_UPDATE, return an older linked history, or claim that no record exists. Those remain
 * explicit server-trust limitations until a separate current-name commitment protocol exists.
 */
object NameProofVerifier {
    const val MAX_PROOF_ENTRIES = 256

    private const val MAX_PROOF_TX_BYTES = 1_000_000
    private const val MAX_TOTAL_PROOF_TX_BYTES = 16 * 1024 * 1024
    private const val NAMECOIN_VERSION = 0x7100L
    private const val OP_NAME_NEW = 0x51
    private const val OP_NAME_FIRSTUPDATE = 0x52
    private const val OP_NAME_UPDATE = 0x53
    private const val OP_NOP = 0x61
    private const val OP_2DROP = 0x6d
    private const val OP_DROP = 0x75
    private const val COIN = 100_000_000L
    private const val MAX_MONEY = 21_000_000L * COIN

    internal fun transactionId(rawTransaction: ByteArray): String = SpvHash.displayHash(SpvHash.sha256d(parseTransaction(rawTransaction).legacySerialization))

    /** Validates transaction/name semantics without claiming any header authentication. */
    fun preflight(
        identifier: ByteArray,
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
    ): VerifiedNameProof = verifyInternal(identifier, entries, chain, authenticateHeaders = false, transactionOrdered = false)

    fun verify(
        identifier: ByteArray,
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
    ): VerifiedNameProof = verifyInternal(identifier, entries, chain, authenticateHeaders = true, transactionOrdered = false)

    /**
     * Allows equal heights but defers their server-provided Merkle positions until authenticated
     * verification. Legacy monolithic preflight remains strictly descending by height.
     */
    fun preflightTransactionOrdered(
        identifier: ByteArray,
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
    ): VerifiedNameProof = verifyInternal(identifier, entries, chain, authenticateHeaders = false, transactionOrdered = true)

    /** Verifies inclusion before enforcing strictly decreasing authenticated (height, position) order. */
    fun verifyTransactionOrdered(
        identifier: ByteArray,
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
    ): VerifiedNameProof = verifyInternal(identifier, entries, chain, authenticateHeaders = true, transactionOrdered = true)

    /** Binds a complete paginated history to the caller's authenticated, most-work selected chain. */
    fun verify(
        identifier: ByteArray,
        history: NameProofHistory,
        chain: AuthenticatedChainView,
    ): VerifiedNameProof {
        if (history.snapshot.height != chain.tipHeight || !history.snapshot.blockHash.equals(chain.bestBlockHash, ignoreCase = true)) {
            fail("paginated snapshot does not match the authenticated selected chain")
        }
        return verifyTransactionOrdered(identifier, history.entries, chain)
    }

    private fun verifyInternal(
        identifier: ByteArray,
        entries: List<NameProofEntry>,
        chain: AuthenticatedChainView,
        authenticateHeaders: Boolean,
        transactionOrdered: Boolean,
    ): VerifiedNameProof {
        if (entries.isEmpty()) fail("empty name proof")
        if (entries.size > MAX_PROOF_ENTRIES) fail("name proof exceeds the entry work budget")
        if (chain.tipHeight < 0) fail("negative authenticated tip")
        if (authenticateHeaders && chain.network != NamecoinNetwork.MAINNET) fail("checkpoint SPV is mainnet-only")
        if (authenticateHeaders && chain.tipHeight < chain.checkpoint.height) fail("authenticated chain is below checkpoint")
        val updates = ArrayList<VerifiedUpdate>(entries.size)
        val txids = HashSet<String>(entries.size)
        var previousHeight = Int.MAX_VALUE
        var totalTransactionBytes = 0L

        for (entry in entries) {
            if (entry.height <= 0 || entry.height > chain.tipHeight) fail("name proof height outside authenticated chain")
            if (entry.height > previousHeight || (entry.height == previousHeight && !transactionOrdered)) {
                fail("name proof heights are not strictly descending")
            }
            previousHeight = entry.height
            if (entry.merklePosition < 0 || entry.merkleBranch.size > 30) fail("invalid Merkle branch")
            if (entry.merkleBranch.any { it.size != 32 }) fail("invalid Merkle node")
            if (entry.rawTransaction.isEmpty() || entry.rawTransaction.size > MAX_PROOF_TX_BYTES) fail("invalid name proof transaction size")
            totalTransactionBytes += entry.rawTransaction.size
            if (totalTransactionBytes > MAX_TOTAL_PROOF_TX_BYTES) fail("name proof exceeds the transaction-byte work budget")
            validateOptionalCheckpointFields(entry)

            val header =
                if (!authenticateHeaders) {
                    null
                } else if (entry.height <= chain.checkpoint.height) {
                    verifyCheckpointHeader(entry, chain.checkpoint)
                } else {
                    val authenticated = chain.headers[entry.height]?.raw ?: fail("missing authenticated post-checkpoint header at ${entry.height}")
                    if (authenticated.size != 80) fail("authenticated header is not 80 bytes")
                    entry.checkpointHeader?.let {
                        if (!it.contentEquals(authenticated)) fail("post-checkpoint header mismatch")
                    }
                    authenticated
                }

            val tx = parseTransaction(entry.rawTransaction)
            val txidInternal = SpvHash.sha256d(tx.legacySerialization)
            val txid = SpvHash.displayHash(txidInternal)
            if (!txids.add(txid)) fail("duplicate transaction in name proof")
            if (authenticateHeaders) verifyMerkle(txidInternal, entry, header!!)
            val nameOutput = validateNameOutput(tx, identifier, entry.height, chain.network)
            updates += VerifiedUpdate(entry.height, tx, txidInternal, txid, nameOutput.first, nameOutput.second, entry.merklePosition)
        }

        for (index in 0 until updates.lastIndex) {
            val newer = updates[index]
            val older = updates[index + 1]
            if (newer.nameOutput.op != OP_NAME_UPDATE) fail("non-oldest update is not NAME_UPDATE")
            val spending =
                newer.tx.inputs.count {
                    it.previousTxid.contentEquals(older.txidInternal) && it.previousVout == older.nameVout.toLong()
                }
            if (spending != 1) fail("update does not have exactly one previous-name-outpoint input")
            val gap = newer.height.toLong() - older.height
            val expiration = expirationAt(newer.height, chain.network)
            val sameBlockOrdered =
                if (gap == 0L && transactionOrdered && authenticateHeaders) {
                    if (newer.merklePosition <= older.merklePosition) {
                        fail("same-block name updates are not in strictly decreasing transaction order")
                    }
                    true
                } else {
                    false
                }
            val deferredSameBlock = gap == 0L && transactionOrdered && !authenticateHeaders
            if (gap < 0 || gap >= expiration || (gap == 0L && !sameBlockOrdered && !deferredSameBlock)) {
                fail("name update expiration gap is invalid")
            }
        }

        val oldest = updates.last()
        if (oldest.height > chain.maxCheckpoint && oldest.nameOutput.op != OP_NAME_FIRSTUPDATE) {
            fail("oldest update is neither checkpoint anchored nor NAME_FIRSTUPDATE")
        }
        val newest = updates.first()
        val age = chain.tipHeight.toLong() - newest.height
        val expiration = expirationAt(newest.height, chain.network)
        if (age < 0) fail("latest name update is above the chain tip")
        return VerifiedNameProof(
            txid = newest.txid,
            height = newest.height,
            nameVout = newest.nameVout,
            name = identifier.copyOf(),
            value = newest.nameOutput.value!!,
            amount = newest.nameOutput.amount,
            expiresIn = (expiration - age).toInt(),
        )
    }

    private fun validateOptionalCheckpointFields(entry: NameProofEntry) {
        val present = listOf(entry.checkpointHeader != null, entry.checkpointHeaderBranch != null, entry.checkpointHeaderRoot != null)
        if (present.any { it } && present.any { !it }) fail("incomplete checkpoint header proof")
        entry.checkpointHeader?.let { if (it.size != 80) fail("malformed checkpoint header") }
        entry.checkpointHeaderRoot?.let { if (it.size != 32) fail("malformed checkpoint root") }
        entry.checkpointHeaderBranch?.let {
            if (it.size > 32 || it.any { node -> node.size != 32 }) fail("malformed checkpoint header branch")
        }
    }

    private fun verifyCheckpointHeader(
        entry: NameProofEntry,
        checkpoint: NamecoinCheckpoint,
    ): ByteArray {
        val raw = entry.checkpointHeader ?: fail("historical entry lacks checkpoint raw header")
        val branch = entry.checkpointHeaderBranch ?: fail("historical entry lacks checkpoint header branch")
        val returnedRoot = entry.checkpointHeaderRoot ?: fail("historical entry lacks checkpoint root")
        val pinnedRoot =
            try {
                checkpoint.headerTreeRoot.spvHexToByteArray()
            } catch (e: NamecoinSpvException) {
                fail("invalid pinned checkpoint root")
            }
        if (!returnedRoot.contentEquals(pinnedRoot)) fail("returned checkpoint root does not equal pinned root")
        if (entry.height == checkpoint.height && !raw.contentEquals(pinnedRaw(checkpoint))) {
            fail("checkpoint-height header does not equal pinned raw header")
        }
        var hash = SpvHash.sha256d(raw)
        var index = entry.height
        branch.forEach { displayNode ->
            hash = SpvHash.merkleStep(hash, displayNode.reversedArray(), index and 1 == 1)
            index = index ushr 1
        }
        if (index != 0) fail("checkpoint header branch is too short for entry height")
        if (!hash.reversedArray().contentEquals(returnedRoot)) fail("checkpoint header branch does not compute returned root")
        return raw
    }

    private fun pinnedRaw(checkpoint: NamecoinCheckpoint): ByteArray =
        try {
            checkpoint.rawHeaderHex.spvHexToByteArray()
        } catch (e: NamecoinSpvException) {
            fail("invalid pinned checkpoint header")
        }

    internal fun expirationAt(
        height: Int,
        network: NamecoinNetwork,
    ): Int =
        when {
            network == NamecoinNetwork.REGTEST -> 30
            height < 24_000 -> 12_000
            height < 48_000 -> height - 12_000
            else -> 36_000
        }

    private fun validateNameOutput(
        tx: SpvTransaction,
        identifier: ByteArray,
        height: Int,
        network: NamecoinNetwork,
    ): Pair<Int, ParsedNameOutput> {
        if (tx.version != NAMECOIN_VERSION) fail("transaction has non-Namecoin version")
        val outputs = tx.outputs.mapIndexedNotNull { index, output -> parseNameOutput(output)?.let { index to it } }
        if (outputs.size != 1) fail("transaction must have exactly one name output")
        val result = outputs.single()
        val output = result.second
        if (output.op != OP_NAME_FIRSTUPDATE && output.op != OP_NAME_UPDATE) fail("wrong name operation")
        if (!output.name.contentEquals(identifier) || output.value == null) fail("name output has wrong identifier or value")
        val minimum = if (network != NamecoinNetwork.MAINNET || height >= 212_500) COIN / 100 else 0
        if (output.amount < minimum || output.amount > MAX_MONEY) fail("name output has invalid amount")
        return result
    }

    private fun verifyMerkle(
        txid: ByteArray,
        entry: NameProofEntry,
        header: ByteArray,
    ) {
        var hash = txid
        var index = entry.merklePosition
        for (node in entry.merkleBranch) {
            val inner = if (index and 1 == 1) node + hash else hash + node
            val innerIsTransaction =
                try {
                    parseTransaction(inner)
                    true
                } catch (_: NameProofException) {
                    false
                }
            if (innerIsTransaction) fail("Merkle inner node is a valid transaction")
            hash = SpvHash.sha256d(inner)
            index = index ushr 1
        }
        if (index != 0) fail("Merkle position is too large for branch")
        if (!hash.contentEquals(header.copyOfRange(36, 68))) fail("transaction is not included at stated height")
    }

    private data class VerifiedUpdate(
        val height: Int,
        val tx: SpvTransaction,
        val txidInternal: ByteArray,
        val txid: String,
        val nameVout: Int,
        val nameOutput: ParsedNameOutput,
        val merklePosition: Int,
    )

    private data class ParsedNameOutput(
        val op: Int,
        val name: ByteArray,
        val value: ByteArray?,
        val amount: Long,
    )

    private fun parseTransaction(raw: ByteArray): SpvTransaction {
        val transaction =
            try {
                parseStandaloneSpvTransaction(raw, requireInputs = true, requireOutputs = true)
            } catch (e: NamecoinSpvException) {
                fail(e.message ?: "malformed transaction")
            }
        if (transaction.inputs.any { it.previousVout > Int.MAX_VALUE }) fail("previous output index overflow")
        return transaction
    }

    private fun parseNameOutput(output: SpvTransactionOutput): ParsedNameOutput? {
        val script = output.script
        if (script.isEmpty() || script[0].toInt() !in OP_NAME_NEW..OP_NAME_UPDATE) return null
        return try {
            val reader = SpvReader(script)
            val op = reader.u8()
            when (op) {
                OP_NAME_NEW -> {
                    reader.push()
                    consumeNameTerminators(reader)
                    ParsedNameOutput(op, byteArrayOf(), null, output.amount)
                }

                OP_NAME_FIRSTUPDATE -> {
                    val name = reader.push()
                    reader.push()
                    val value = reader.push()
                    consumeNameTerminators(reader)
                    ParsedNameOutput(op, name, value, output.amount)
                }

                OP_NAME_UPDATE -> {
                    val name = reader.push()
                    val value = reader.push()
                    consumeNameTerminators(reader)
                    ParsedNameOutput(op, name, value, output.amount)
                }

                else -> {
                    null
                }
            }
        } catch (_: NamecoinSpvException) {
            null
        } catch (_: NameProofException) {
            null
        }
    }

    private fun consumeNameTerminators(reader: SpvReader) {
        var count = 0
        while (reader.remaining > 0) {
            val opcode = reader.data[reader.position].toInt() and 0xff
            if (opcode != OP_DROP && opcode != OP_2DROP && opcode != OP_NOP) break
            reader.u8()
            count++
        }
        if (count == 0) fail("missing name terminator")
    }

    private fun fail(message: String): Nothing = throw NameProofException(message)
}
