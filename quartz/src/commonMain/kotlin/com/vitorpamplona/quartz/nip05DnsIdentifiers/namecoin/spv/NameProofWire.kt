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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ElectrumChainTip(
    val height: Int,
    val header: NamecoinHeader,
)

/** Strict Electrum protocol parsing; no unknown fields, duplicate keys or silent count truncation. */
object NameProofWire {
    private const val MAX_ENTRIES = NameProofVerifier.MAX_PROOF_ENTRIES
    const val MAX_PAGE_ENTRIES = 100
    const val MAX_CURSOR_BYTES = 4 * 1024
    const val MAX_PAGE_WIRE_BYTES = 16 * 1024 * 1024
    const val JSON_RPC_ENVELOPE_RESERVE_BYTES = 1024
    private const val MAX_TX_BYTES = 1_000_000
    private const val MAX_SERIALIZED_HEADER_BYTES = 1_000_000
    private const val MAX_CONCATENATED_HEADER_BYTES = 32 * 1024 * 1024
    private val json = Json

    fun scriptHash(identifier: ByteArray): String {
        if (identifier.isEmpty() || identifier.size > 255) throw NameProofException("invalid identifier length")
        val script = byteArrayOf(0x53) + push(identifier) + push(byteArrayOf()) + byteArrayOf(0x6d, 0x75, 0x6a)
        return sha256(script).reversedArray().toSpvHex()
    }

    fun parseVersionResponse(
        raw: String,
        expectedId: Int,
    ) {
        val values = envelope(raw, expectedId) as? JsonArray ?: throw NameProofException("server.version result is not an array")
        if (values.size != 2 || values.any { it !is JsonPrimitive || !it.isString }) {
            throw NameProofException("malformed server.version result")
        }
        if ((values[1] as JsonPrimitive).content != "1.4.3") {
            throw NameProofException("server did not negotiate Electrum protocol 1.4.3")
        }
    }

    /** Pagination requires Electrum 1.4.3 or later; the legacy monolithic probe remains pinned to 1.4.3. */
    fun parseNegotiatedVersionResponse(
        raw: String,
        expectedId: Int,
    ): String {
        val values = envelope(raw, expectedId) as? JsonArray ?: throw NameProofException("server.version result is not an array")
        if (values.size != 2 || values.any { it !is JsonPrimitive || !it.isString }) {
            throw NameProofException("malformed server.version result")
        }
        val negotiated = (values[1] as JsonPrimitive).content
        val parts = negotiated.split('.')
        if (parts.size != 3 || parts.any { !it.matches(NON_NEGATIVE_INT) }) {
            throw NameProofException("malformed negotiated protocol version")
        }
        val numbers = parts.map { it.toIntOrNull() ?: throw NameProofException("protocol version overflow") }
        if (numbers[0] < 1 || (numbers[0] == 1 && (numbers[1] < 4 || (numbers[1] == 4 && numbers[2] < 3)))) {
            throw NameProofException("server did not negotiate Electrum protocol 1.4.3 or later")
        }
        return negotiated
    }

    /** Returns null only when the optional pagination capability is absent. */
    fun parseFeaturesResponse(
        raw: String,
        expectedId: Int,
    ): NameProofPageFeatures? {
        val features = envelope(raw, expectedId) as? JsonObject ?: throw NameProofException("server.features result is not an object")
        val capability = features[PAGE_FEATURE] ?: return null
        val value = capability as? JsonObject ?: throw NameProofException("name proof page capability is not an object")
        exactFields(value, FEATURE_FIELDS, emptySet(), "name proof page capability")
        if (integer(value["version"], positive = true) != 1 || integer(value["cursor_version"], positive = true) != 1) {
            throw NameProofException("unsupported name proof page capability version")
        }
        val parsed = FEATURE_LIMIT_FIELDS.associateWith { field -> integer(value[field], positive = true) }
        if (parsed.getValue("hard_max_entries") > MAX_PAGE_ENTRIES ||
            parsed.getValue("default_max_entries") > parsed.getValue("hard_max_entries") ||
            parsed.getValue("default_max_bytes") > parsed.getValue("hard_max_bytes")
        ) {
            throw NameProofException("inconsistent name proof page capability limits")
        }
        return NameProofPageFeatures(
            defaultMaxEntries = parsed.getValue("default_max_entries"),
            hardMaxEntries = parsed.getValue("hard_max_entries"),
            defaultMaxBytes = parsed.getValue("default_max_bytes"),
            hardMaxBytes = parsed.getValue("hard_max_bytes"),
            maxCursorBytes = parsed.getValue("max_cursor_bytes"),
            maxScanned = parsed.getValue("max_scanned"),
            maxRows = parsed.getValue("max_rows"),
        )
    }

    fun parseProofResponse(
        raw: String,
        expectedId: Int,
        requestedScriptHash: String,
    ): List<NameProofEntry> {
        if (!requestedScriptHash.matches(HASH)) throw NameProofException("invalid requested scripthash")
        val result = envelope(raw, expectedId) as? JsonObject ?: throw NameProofException("name proof is not an object")
        if (result.size != 1 || result.keys.single() != requestedScriptHash) {
            throw NameProofException("name proof map does not contain exactly the requested scripthash")
        }
        val entries = result[requestedScriptHash] as? JsonArray ?: throw NameProofException("name proof history is not a list")
        if (entries.size > MAX_ENTRIES) throw NameProofException("name proof history is too long")
        var previousHeight = Int.MAX_VALUE
        return entries.map { element ->
            val entry = parseEntry(element)
            if (entry.height >= previousHeight) throw NameProofException("name proof heights are not strictly descending")
            previousHeight = entry.height
            entry
        }
    }

    /**
     * Parses one page and charges two independent limits: the compact result body and the actual
     * received JSON-RPC frame. The shared [budget] is charged before JSON parsing or RPC error
     * classification, including malformed and error responses. Equal heights are allowed here;
     * their positions are authenticated later by [NameProofVerifier.verifyTransactionOrdered].
     */
    fun parsePageResponse(
        raw: String,
        expectedId: Int,
        requestedScriptHash: String,
        checkpointHeight: Int,
        cursor: String?,
        maxEntries: Int,
        maxBytes: Int,
        maxWireBytes: Int,
        maxCursorBytes: Int,
        wireBytes: Int,
        budget: NameProofPageBudget,
    ): NameProofPage {
        val rawBytes = raw.encodeToByteArray().size
        if (!requestedScriptHash.matches(HASH)) throw NameProofException("invalid requested scripthash")
        if (checkpointHeight < 0 ||
            maxEntries !in 1..MAX_PAGE_ENTRIES ||
            maxBytes <= 0 ||
            maxWireBytes <= 0 ||
            maxCursorBytes !in 1..MAX_CURSOR_BYTES ||
            wireBytes < rawBytes ||
            wireBytes <= 0
        ) {
            throw NameProofException("invalid name proof page parser budget")
        }
        validateCursor(cursor, maxCursorBytes, "request cursor")
        if (wireBytes > maxWireBytes) throw NameProofException("name proof page exceeds its byte budget")
        budget.chargeResponse(wireBytes)
        val result = pageEnvelope(raw, expectedId)
        val page = result as? JsonObject ?: throw NameProofException("name proof page is not an object")
        exactFields(page, PAGE_FIELDS, emptySet(), "name proof page")
        if (integer(page["version"], positive = true) != 1) throw NameProofException("unsupported name proof page version")
        if (string(page["scripthash"]) != requestedScriptHash) throw NameProofException("name proof page scripthash mismatch")
        if (integer(page["cp_height"], positive = false) != checkpointHeight) throw NameProofException("name proof page checkpoint mismatch")
        val echoedCursor = nullableString(page["cursor"], maxCursorBytes, "page cursor")
        if (echoedCursor != cursor) throw NameProofException("name proof page cursor echo mismatch")

        val snapshotObject = page["snapshot"] as? JsonObject ?: throw NameProofException("name proof snapshot is not an object")
        exactFields(snapshotObject, setOf("height", "block_hash"), emptySet(), "name proof snapshot")
        val snapshotHeight = integer(snapshotObject["height"], positive = false)
        if (checkpointHeight > snapshotHeight) throw NameProofException("checkpoint exceeds name proof snapshot")
        val snapshot =
            NameProofPageSnapshot(
                height = snapshotHeight,
                blockHash = hash(snapshotObject["block_hash"]).toSpvHex(),
            )

        val updateElements = page["updates"] as? JsonArray ?: throw NameProofException("name proof page updates are not a list")
        if (updateElements.size > maxEntries) throw NameProofException("name proof page exceeds its entry budget")
        val updates = mutableListOf<NameProofEntry>()
        val txids = mutableSetOf<String>()
        var previousHeight = Int.MAX_VALUE
        for (element in updateElements) {
            val entry = parseEntry(element)
            if (entry.height > snapshotHeight) throw NameProofException("name proof update exceeds snapshot")
            if (entry.height > previousHeight) throw NameProofException("name proof page heights increased")
            if (!txids.add(NameProofVerifier.transactionId(entry.rawTransaction))) {
                throw NameProofException("duplicate txid in name proof page")
            }
            previousHeight = entry.height
            updates += entry
        }

        val complete = boolean(page["complete"])
        val terminal =
            when (val terminalElement = page["terminal"]) {
                is JsonNull -> null
                else -> NameProofTerminal.parse(string(terminalElement))
            }
        val nextCursor = nullableString(page["next_cursor"], maxCursorBytes, "next cursor")
        if (complete) {
            if (terminal == null || nextCursor != null) throw NameProofException("completed page has inconsistent terminal fields")
        } else if (terminal != null || nextCursor == null || updates.isEmpty()) {
            throw NameProofException("nonfinal page has inconsistent terminal fields")
        }
        if (updates.isEmpty()) {
            val validEmpty =
                complete &&
                    nextCursor == null &&
                    (
                        (cursor == null && terminal == NameProofTerminal.HISTORY_END) ||
                            (cursor != null && terminal == NameProofTerminal.EXPIRED_GAP)
                    )
            if (!validEmpty) throw NameProofException("empty page violates terminal invariants")
        }
        if (terminal == NameProofTerminal.CHECKPOINT && (updates.isEmpty() || updates.last().checkpointHeader == null)) {
            throw NameProofException("checkpoint terminal lacks its checkpoint entry and header")
        }
        val encodedBytes = result.toString().encodeToByteArray().size
        if (encodedBytes > maxBytes) throw NameProofException("name proof page exceeds its byte budget")
        return NameProofPage(
            scriptHash = requestedScriptHash,
            checkpointHeight = checkpointHeight,
            cursor = cursor,
            snapshot = snapshot,
            updates = updates.toList(),
            complete = complete,
            terminal = terminal,
            nextCursor = nextCursor,
            encodedBytes = encodedBytes,
            wireBytes = wireBytes,
        )
    }

    private fun parseEntry(element: JsonElement): NameProofEntry {
        val item = element as? JsonObject ?: throw NameProofException("name proof entry is not an object")
        exactFields(item, setOf("height", "tx", "tx_merkle"), setOf("header"), "name proof entry")
        val height = integer(item["height"], positive = true)
        val tx = hex(item["tx"], maxBytes = MAX_TX_BYTES, nonEmpty = true)
        val merkle = item["tx_merkle"] as? JsonObject ?: throw NameProofException("tx_merkle is not an object")
        exactFields(merkle, setOf("merkle", "pos"), emptySet(), "tx_merkle")
        val position = integer(merkle["pos"], positive = false)
        val branch = hashArray(merkle["merkle"], 30).map { it.reversedArray() }
        var checkpointHeader: ByteArray? = null
        var checkpointBranch: List<ByteArray>? = null
        var checkpointRoot: ByteArray? = null
        item["header"]?.let { headerElement ->
            val header = headerElement as? JsonObject ?: throw NameProofException("checkpoint header is not an object")
            exactFields(header, setOf("header", "branch", "root"), emptySet(), "checkpoint header")
            checkpointHeader = serializedPureHeader(header["header"])
            checkpointBranch = hashArray(header["branch"], 32)
            checkpointRoot = hash(header["root"])
        }
        return NameProofEntry(height, tx, branch, position, checkpointHeader, checkpointBranch, checkpointRoot)
    }

    fun parseTipResponse(
        raw: String,
        expectedId: Int,
    ): ElectrumChainTip {
        val result = envelope(raw, expectedId) as? JsonObject ?: throw NameProofException("headers.subscribe result is not an object")
        exactFields(result, setOf("height", "hex"), emptySet(), "headers.subscribe result")
        return ElectrumChainTip(integer(result["height"], positive = true), serializedFullHeader(result["hex"]))
    }

    fun parseHeaderResponse(
        raw: String,
        expectedId: Int,
    ): NamecoinHeader = serializedFullHeader(envelope(raw, expectedId))

    fun parseHeadersResponse(
        raw: String,
        expectedId: Int,
        expectedCount: Int? = null,
        maximumCount: Int = 2016,
    ): List<NamecoinHeader> {
        val result = envelope(raw, expectedId) as? JsonObject ?: throw NameProofException("blockchain.block.headers result is not an object")
        exactFields(result, setOf("hex", "count", "max"), emptySet(), "blockchain.block.headers result")
        val count = integer(result["count"], positive = false)
        val serverMaximum = integer(result["max"], positive = false)
        if (count > maximumCount || serverMaximum > maximumCount || count > serverMaximum || (expectedCount != null && count != expectedCount)) {
            throw NameProofException("unexpected blockchain.block.headers count")
        }
        val bytes = hex(result["hex"], maxBytes = MAX_CONCATENATED_HEADER_BYTES, nonEmpty = count > 0)
        return try {
            NamecoinHeader.parseConcatenated(bytes, count, maximumCount)
        } catch (e: NamecoinSpvException) {
            throw NameProofException(e.message ?: "malformed concatenated headers")
        }
    }

    private fun serializedFullHeader(value: JsonElement?): NamecoinHeader {
        val raw = hex(value, maxBytes = MAX_SERIALIZED_HEADER_BYTES, nonEmpty = true)
        return try {
            NamecoinHeader.parse(raw)
        } catch (e: NamecoinSpvException) {
            throw NameProofException(e.message ?: "malformed serialized header")
        }
    }

    private fun serializedPureHeader(value: JsonElement?): ByteArray {
        val raw = hex(value, maxBytes = MAX_SERIALIZED_HEADER_BYTES, nonEmpty = true)
        if (raw.size == 80) return raw
        return try {
            NamecoinHeader.parse(raw).pure80
        } catch (e: NamecoinSpvException) {
            throw NameProofException(e.message ?: "malformed checkpoint header")
        }
    }

    private fun pageEnvelope(
        raw: String,
        expectedId: Int,
    ): JsonElement {
        rejectDuplicateJsonKeys(raw)
        val root =
            try {
                json.parseToJsonElement(raw) as? JsonObject
            } catch (e: Exception) {
                throw NameProofException("invalid JSON-RPC response: ${e.message}")
            } ?: throw NameProofException("JSON-RPC response is not an object")
        exactFields(root, setOf("id"), setOf("jsonrpc", "result", "error"), "JSON-RPC response")
        if (integer(root["id"], positive = false) != expectedId) throw NameProofException("JSON-RPC response id mismatch")
        root["jsonrpc"]?.let {
            if (it !is JsonPrimitive || !it.isString || it.content != "2.0") throw NameProofException("wrong JSON-RPC version")
        }
        val result = root["result"]
        val error = root["error"]
        if (result != null && error != null && error !is JsonNull) {
            throw NameProofException("JSON-RPC response contains both result and error")
        }
        if (error != null && error !is JsonNull) {
            val value = error as? JsonObject ?: throw NameProofException("JSON-RPC error is not an object")
            exactFields(value, setOf("code", "message"), setOf("data"), "JSON-RPC error")
            throw NameProofRpcException(signedInteger(value["code"]), string(value["message"]))
        }
        return result ?: throw NameProofException("JSON-RPC response has neither result nor error")
    }

    private fun validateCursor(
        cursor: String?,
        maximumBytes: Int,
        description: String,
    ) {
        if (cursor != null && (cursor.isEmpty() || cursor.encodeToByteArray().size > maximumBytes)) {
            throw NameProofException("$description violates the cursor byte ceiling")
        }
    }

    private fun nullableString(
        value: JsonElement?,
        maximumBytes: Int,
        description: String,
    ): String? =
        when (value) {
            is JsonNull -> null
            else -> string(value).also { validateCursor(it, maximumBytes, description) }
        }

    private fun string(value: JsonElement?): String {
        val primitive = value as? JsonPrimitive ?: throw NameProofException("expected string")
        return if (primitive.isString) primitive.content else throw NameProofException("expected string")
    }

    private fun boolean(value: JsonElement?): Boolean =
        when ((value as? JsonPrimitive)?.takeIf { !it.isString }?.content) {
            "true" -> true
            "false" -> false
            else -> throw NameProofException("expected boolean")
        }

    private fun signedInteger(value: JsonElement?): Int {
        val primitive = value as? JsonPrimitive ?: throw NameProofException("expected integer")
        if (primitive.isString || !primitive.content.matches(SIGNED_INT)) throw NameProofException("expected bounded integer")
        return primitive.content.toIntOrNull() ?: throw NameProofException("integer overflow")
    }

    private fun envelope(
        raw: String,
        expectedId: Int,
    ): JsonElement {
        rejectDuplicateJsonKeys(raw)
        val root =
            try {
                json.parseToJsonElement(raw) as? JsonObject
            } catch (e: Exception) {
                throw NameProofException("invalid JSON-RPC response: ${e.message}")
            } ?: throw NameProofException("JSON-RPC response is not an object")
        exactFields(root, setOf("id", "result"), setOf("jsonrpc", "error"), "JSON-RPC response")
        if (integer(root["id"], positive = false) != expectedId) throw NameProofException("JSON-RPC response id mismatch")
        root["jsonrpc"]?.let {
            if (it !is JsonPrimitive || !it.isString || it.content != "2.0") throw NameProofException("wrong JSON-RPC version")
        }
        val result = root["result"]!!
        val error = root["error"]
        if (result !is JsonNull && error != null && error !is JsonNull) {
            throw NameProofException("JSON-RPC response contains both result and error")
        }
        if (error != null && error !is JsonNull) throw NameProofException("ElectrumX returned an error")
        return result
    }

    private fun exactFields(
        value: JsonObject,
        required: Set<String>,
        optional: Set<String>,
        description: String,
    ) {
        if (!value.keys.containsAll(required) || value.keys.any { it !in required && it !in optional }) {
            throw NameProofException("$description has wrong fields")
        }
    }

    private fun integer(
        value: JsonElement?,
        positive: Boolean,
    ): Int {
        val primitive = value as? JsonPrimitive ?: throw NameProofException("expected integer")
        if (primitive.isString || !primitive.content.matches(if (positive) POSITIVE_INT else NON_NEGATIVE_INT)) {
            throw NameProofException("expected bounded integer")
        }
        return primitive.content.toIntOrNull() ?: throw NameProofException("integer overflow")
    }

    private fun hashArray(
        value: JsonElement?,
        maximum: Int,
    ): List<ByteArray> {
        val values = value as? JsonArray ?: throw NameProofException("expected hash list")
        if (values.size > maximum) throw NameProofException("hash list is too long")
        return values.map { hash(it) }
    }

    private fun hash(value: JsonElement?): ByteArray = hex(value, exactBytes = 32)

    private fun hex(
        value: JsonElement?,
        exactBytes: Int? = null,
        maxBytes: Int = Int.MAX_VALUE,
        nonEmpty: Boolean = false,
    ): ByteArray {
        val primitive = value as? JsonPrimitive ?: throw NameProofException("expected hex string")
        val text = if (primitive.isString) primitive.content else throw NameProofException("expected hex string")
        if (text.length % 2 != 0 ||
            text.length / 2 > maxBytes ||
            (exactBytes != null && text.length != exactBytes * 2) ||
            (nonEmpty && text.isEmpty())
        ) {
            throw NameProofException("invalid hex length")
        }
        if (!text.matches(HEX)) throw NameProofException("invalid hex characters")
        return try {
            text.spvHexToByteArray()
        } catch (e: NamecoinSpvException) {
            throw NameProofException("invalid hex characters")
        }
    }

    private fun push(value: ByteArray): ByteArray =
        when {
            value.size < 0x4c -> byteArrayOf(value.size.toByte()) + value
            value.size <= 0xff -> byteArrayOf(0x4c, value.size.toByte()) + value
            else -> throw NameProofException("name index push is too long")
        }

    private val HEX = Regex("[0-9a-fA-F]*")
    private val HASH = Regex("[0-9a-fA-F]{64}")
    private val POSITIVE_INT = Regex("[1-9][0-9]*")
    private val NON_NEGATIVE_INT = Regex("0|[1-9][0-9]*")
    private val SIGNED_INT = Regex("0|-?[1-9][0-9]*")
    private const val PAGE_FEATURE = "namecoin_name_value_proof_page"
    private val FEATURE_LIMIT_FIELDS =
        setOf("default_max_entries", "hard_max_entries", "default_max_bytes", "hard_max_bytes", "max_cursor_bytes", "max_scanned", "max_rows")
    private val FEATURE_FIELDS = FEATURE_LIMIT_FIELDS + setOf("version", "cursor_version")
    private val PAGE_FIELDS =
        setOf("version", "scripthash", "cp_height", "cursor", "snapshot", "updates", "complete", "terminal", "next_cursor")
}

/** JsonObject collapses duplicate keys, so reject them in a token-level prepass first. */
internal fun rejectDuplicateJsonKeys(raw: String) {
    JsonObjectKeyValidator(raw).validate()
}

private class JsonObjectKeyValidator(
    private val text: String,
) {
    private var position = 0

    fun validate() {
        whitespace()
        value(0)
        whitespace()
        if (position != text.length) invalid()
    }

    private fun value(depth: Int) {
        if (depth > MAX_DEPTH || position >= text.length) invalid()
        when (text[position]) {
            '{' -> objectValue(depth + 1)
            '[' -> arrayValue(depth + 1)
            '"' -> stringValue(decode = false)
            else -> scalarValue()
        }
    }

    private fun objectValue(depth: Int) {
        expect('{')
        whitespace()
        if (take('}')) return
        val keys = mutableSetOf<String>()
        while (true) {
            whitespace()
            if (position >= text.length || text[position] != '"') invalid()
            if (!keys.add(stringValue(decode = true))) throw NameProofException("duplicate JSON object key")
            whitespace()
            expect(':')
            whitespace()
            value(depth)
            whitespace()
            if (take('}')) return
            expect(',')
        }
    }

    private fun arrayValue(depth: Int) {
        expect('[')
        whitespace()
        if (take(']')) return
        while (true) {
            whitespace()
            value(depth)
            whitespace()
            if (take(']')) return
            expect(',')
        }
    }

    private fun stringValue(decode: Boolean): String {
        val start = position
        expect('"')
        while (position < text.length) {
            when (val char = text[position++]) {
                '"' -> {
                    if (!decode) return ""
                    val token = text.substring(start, position)
                    return try {
                        (Json.parseToJsonElement(token) as JsonPrimitive).content
                    } catch (_: Exception) {
                        invalid()
                    }
                }

                '\\' -> {
                    if (position >= text.length) invalid()
                    when (val escaped = text[position++]) {
                        'u' -> {
                            repeat(4) {
                                if (position >= text.length) invalid()
                                val digit = text[position++]
                                if (digit !in '0'..'9' && digit !in 'a'..'f' && digit !in 'A'..'F') invalid()
                            }
                        }

                        '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> {}

                        else -> {
                            throw NameProofException("invalid JSON escape: $escaped")
                        }
                    }
                }

                else -> {
                    if (char < ' ') invalid()
                }
            }
        }
        invalid()
    }

    private fun scalarValue() {
        val start = position
        while (position < text.length && text[position] !in SCALAR_DELIMITERS) position++
        if (start == position) invalid()
        try {
            val scalar = Json.parseToJsonElement(text.substring(start, position))
            if (scalar !is JsonPrimitive) invalid()
        } catch (_: Exception) {
            invalid()
        }
    }

    private fun whitespace() {
        while (position < text.length && text[position] in JSON_WHITESPACE) position++
    }

    private fun expect(expected: Char) {
        if (position >= text.length || text[position] != expected) invalid()
        position++
    }

    private fun take(expected: Char): Boolean {
        if (position < text.length && text[position] == expected) {
            position++
            return true
        }
        return false
    }

    private fun invalid(): Nothing = throw NameProofException("invalid JSON-RPC token structure")

    private companion object {
        const val MAX_DEPTH = 128
        const val JSON_WHITESPACE = " \t\r\n"
        const val SCALAR_DELIMITERS = ",]} \t\r\n"
    }
}
