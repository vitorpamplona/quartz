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
            val item = element as? JsonObject ?: throw NameProofException("name proof entry is not an object")
            exactFields(item, setOf("height", "tx", "tx_merkle"), setOf("header"), "name proof entry")
            val height = integer(item["height"], positive = true)
            if (height >= previousHeight) throw NameProofException("name proof heights are not strictly descending")
            previousHeight = height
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
            NameProofEntry(height, tx, branch, position, checkpointHeader, checkpointBranch, checkpointRoot)
        }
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
        root["error"]?.let { if (it !is JsonNull) throw NameProofException("ElectrumX returned an error") }
        return root["result"]!!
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
