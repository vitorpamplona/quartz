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

class NamecoinSpvException(
    message: String,
) : Exception(message)

internal object SpvHash {
    fun sha256d(value: ByteArray): ByteArray = sha256(sha256(value))

    fun displayHash(internal: ByteArray): String = internal.reversedArray().toSpvHex()

    fun merkleStep(
        hash: ByteArray,
        node: ByteArray,
        odd: Boolean,
    ): ByteArray = sha256d(if (odd) node + hash else hash + node)
}

internal fun ByteArray.toSpvHex(): String {
    val digits = "0123456789abcdef"
    val result = CharArray(size * 2)
    forEachIndexed { index, byte ->
        val value = byte.toInt() and 0xff
        result[index * 2] = digits[value ushr 4]
        result[index * 2 + 1] = digits[value and 15]
    }
    return result.concatToString()
}

internal fun String.spvHexToByteArray(): ByteArray {
    if (length % 2 != 0 || any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
        throw NamecoinSpvException("invalid hexadecimal data")
    }
    return ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }
}

internal class SpvReader(
    val data: ByteArray,
    offset: Int = 0,
    private val limit: Int = data.size,
) {
    var position = offset
        private set

    val remaining: Int
        get() = limit - position

    init {
        if (offset < 0 || limit < offset || limit > data.size) throw NamecoinSpvException("invalid reader bounds")
    }

    fun bytes(count: Int): ByteArray {
        take(count)
        return data.copyOfRange(position - count, position)
    }

    fun skip(count: Int) {
        take(count)
    }

    fun u8(): Int {
        take(1)
        return data[position - 1].toInt() and 0xff
    }

    fun u16(): Int {
        take(2)
        return (data[position - 2].toInt() and 0xff) or ((data[position - 1].toInt() and 0xff) shl 8)
    }

    fun u32(): Long {
        take(4)
        var result = 0L
        for (index in 3 downTo 0) result = (result shl 8) or (data[position - 4 + index].toLong() and 0xff)
        return result
    }

    fun i64(): Long {
        take(8)
        var result = 0L
        for (index in 7 downTo 0) result = (result shl 8) or (data[position - 8 + index].toLong() and 0xff)
        return result
    }

    fun compactSize(): Long =
        when (val first = u8()) {
            0xfd -> u16().toLong().also { if (it < 0xfd) throw NamecoinSpvException("non-canonical compact size") }
            0xfe -> u32().also { if (it <= 0xffff) throw NamecoinSpvException("non-canonical compact size") }
            0xff -> i64().also { if (it < 0 || it <= 0xffffffffL) throw NamecoinSpvException("non-canonical or oversized compact size") }
            else -> first.toLong()
        }

    fun count(): Int {
        val value = compactSize()
        if (value < 0 || value > Int.MAX_VALUE || value > remaining) throw NamecoinSpvException("invalid collection size")
        return value.toInt()
    }

    fun varBytes(): ByteArray {
        val size = compactSize()
        if (size < 0 || size > remaining) throw NamecoinSpvException("invalid byte string size")
        return bytes(size.toInt())
    }

    fun push(): ByteArray {
        val opcode = u8()
        if (opcode == 0) return ByteArray(0)
        if (opcode > 0x4e) throw NamecoinSpvException("expected pushed data")
        return when (opcode) {
            in 1..0x4b -> {
                bytes(opcode)
            }

            0x4c -> {
                bytes(u8())
            }

            0x4d -> {
                bytes(u16())
            }

            0x4e -> {
                val size = u32()
                if (size > remaining) throw NamecoinSpvException("oversized push")
                bytes(size.toInt())
            }

            else -> {
                throw NamecoinSpvException("invalid push opcode")
            }
        }
    }

    private fun take(count: Int) {
        if (count < 0 || count > remaining) throw NamecoinSpvException("truncated serialized data")
        position += count
    }
}

internal data class SpvTransactionInput(
    val previousTxid: ByteArray,
    val previousVout: Long,
    val script: ByteArray,
)

internal data class SpvTransactionOutput(
    val amount: Long,
    val script: ByteArray,
)

internal data class SpvTransaction(
    val version: Long,
    val inputs: List<SpvTransactionInput>,
    val outputs: List<SpvTransactionOutput>,
    val legacySerialization: ByteArray,
)

/** Parses exactly one transaction and leaves the reader immediately after its locktime. */
internal fun parseSpvTransaction(
    reader: SpvReader,
    requireInputs: Boolean,
    requireOutputs: Boolean,
): SpvTransaction {
    val start = reader.position
    val version = reader.u32()
    val inputCountStart: Int
    var inputCount = reader.count()
    val segwit = inputCount == 0
    if (segwit) {
        if (reader.u8() != 1) throw NamecoinSpvException("invalid SegWit marker or flag")
        inputCountStart = reader.position
        inputCount = reader.count()
    } else {
        inputCountStart = start + 4
    }
    if (requireInputs && inputCount <= 0) throw NamecoinSpvException("transaction has no inputs")
    val inputs =
        ArrayList<SpvTransactionInput>(inputCount).also { list ->
            repeat(inputCount) {
                val previousTxid = reader.bytes(32)
                val previousVout = reader.u32()
                val script = reader.varBytes()
                reader.u32()
                list += SpvTransactionInput(previousTxid, previousVout, script)
            }
        }
    val outputCount = reader.count()
    if (requireOutputs && outputCount <= 0) throw NamecoinSpvException("transaction has no outputs")
    val outputs =
        ArrayList<SpvTransactionOutput>(outputCount).also { list ->
            repeat(outputCount) { list += SpvTransactionOutput(reader.i64(), reader.varBytes()) }
        }
    val bodyEnd = reader.position
    if (segwit) {
        var hasWitness = false
        repeat(inputCount) {
            val witnessItems = reader.count()
            if (witnessItems > 0) hasWitness = true
            repeat(witnessItems) { reader.varBytes() }
        }
        if (!hasWitness) throw NamecoinSpvException("superfluous empty witness serialization")
    }
    val lockTimeStart = reader.position
    reader.u32()
    val end = reader.position
    val legacy =
        if (segwit) {
            reader.data.copyOfRange(start, start + 4) +
                reader.data.copyOfRange(inputCountStart, bodyEnd) +
                reader.data.copyOfRange(lockTimeStart, end)
        } else {
            reader.data.copyOfRange(start, end)
        }
    return SpvTransaction(version, inputs, outputs, legacy)
}

internal fun parseStandaloneSpvTransaction(
    raw: ByteArray,
    requireInputs: Boolean,
    requireOutputs: Boolean,
): SpvTransaction {
    val reader = SpvReader(raw)
    val transaction = parseSpvTransaction(reader, requireInputs, requireOutputs)
    if (reader.remaining != 0) throw NamecoinSpvException("trailing transaction data")
    return transaction
}
