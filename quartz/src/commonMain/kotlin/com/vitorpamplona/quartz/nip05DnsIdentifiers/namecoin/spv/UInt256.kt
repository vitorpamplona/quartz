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

/** Minimal fixed-width unsigned 256-bit arithmetic; no floating point or JVM BigInteger. */
internal class UInt256 private constructor(
    private val limbs: LongArray,
) : Comparable<UInt256> {
    init {
        require(limbs.size == 8 && limbs.all { it in 0..MASK })
    }

    override fun compareTo(other: UInt256): Int {
        for (index in 7 downTo 0) {
            if (limbs[index] != other.limbs[index]) return limbs[index].compareTo(other.limbs[index])
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is UInt256 && compareTo(other) == 0

    override fun hashCode(): Int = limbs.contentHashCode()

    override fun toString(): String = toHex()

    fun toHex(): String {
        val out = StringBuilder(64)
        for (index in 7 downTo 0) out.append(limbs[index].toString(16).padStart(8, '0'))
        return out.toString()
    }

    fun isZero(): Boolean = limbs.all { it == 0L }

    fun add(other: UInt256): UInt256 {
        val result = LongArray(8)
        var carry = 0L
        for (index in 0..7) {
            val sum = limbs[index] + other.limbs[index] + carry
            result[index] = sum and MASK
            carry = sum ushr 32
        }
        if (carry != 0L) throw NamecoinSpvException("256-bit arithmetic overflow")
        return UInt256(result)
    }

    fun subtract(other: UInt256): UInt256 {
        if (this < other) throw NamecoinSpvException("256-bit arithmetic underflow")
        val result = LongArray(8)
        var borrow = 0L
        for (index in 0..7) {
            var value = limbs[index] - other.limbs[index] - borrow
            if (value < 0) {
                value += BASE
                borrow = 1
            } else {
                borrow = 0
            }
            result[index] = value
        }
        return UInt256(result)
    }

    /** The only consensus multiplier is the clamped retarget timespan (at most 4,838,400). */
    fun multiplyTimespan(factor: Long): UInt256 {
        if (factor !in 0..4_838_400) throw NamecoinSpvException("invalid retarget timespan")
        val result = LongArray(8)
        var carry = 0L
        for (index in 0..7) {
            val product = limbs[index] * factor + carry
            result[index] = product and MASK
            carry = product ushr 32
        }
        if (carry != 0L) throw NamecoinSpvException("retarget target overflow")
        return UInt256(result)
    }

    fun divide(divisor: UInt256): UInt256 {
        if (divisor.isZero()) throw NamecoinSpvException("256-bit division by zero")
        if (this < divisor) return ZERO
        var quotient = ZERO
        var remainder = ZERO
        for (bit in bitLength() - 1 downTo 0) {
            remainder = remainder.shiftLeftOne()
            if (bit(bit)) remainder = remainder.add(SMALL_ONE)
            if (remainder >= divisor) {
                remainder = remainder.subtract(divisor)
                quotient = quotient.withBit(bit)
            }
        }
        return quotient
    }

    fun toCompact(): Long {
        var size = (bitLength() + 7) / 8
        var compact =
            if (size <= 3) {
                limbs[0] shl (8 * (3 - size))
            } else {
                shiftRightBytes(size - 3).limbs[0]
            }
        if (compact and 0x00800000L != 0L) {
            compact = compact ushr 8
            size++
        }
        return (compact and 0x007fffffL) or (size.toLong() shl 24)
    }

    private fun bitLength(): Int {
        for (index in 7 downTo 0) {
            val limb = limbs[index]
            if (limb != 0L) return index * 32 + (64 - limb.countLeadingZeroBits())
        }
        return 0
    }

    private fun bit(index: Int): Boolean = index >= 0 && limbs[index / 32] and (1L shl (index % 32)) != 0L

    private fun withBit(index: Int): UInt256 {
        val result = limbs.copyOf()
        result[index / 32] = result[index / 32] or (1L shl (index % 32))
        return UInt256(result)
    }

    private fun shiftLeftOne(): UInt256 {
        val result = LongArray(8)
        var carry = 0L
        for (index in 0..7) {
            result[index] = ((limbs[index] shl 1) and MASK) or carry
            carry = limbs[index] ushr 31
        }
        if (carry != 0L) throw NamecoinSpvException("256-bit division overflow")
        return UInt256(result)
    }

    private fun shiftRightBytes(count: Int): UInt256 {
        if (count >= 32) return ZERO
        val result = LongArray(8)
        val wholeWords = count / 4
        val remainingBytes = count % 4
        for (index in 0..7) {
            val source = index + wholeWords
            if (source > 7) continue
            var value = limbs[source] ushr (remainingBytes * 8)
            if (remainingBytes != 0 && source < 7) value = value or ((limbs[source + 1] and ((1L shl (remainingBytes * 8)) - 1)) shl (32 - remainingBytes * 8))
            result[index] = value and MASK
        }
        return UInt256(result)
    }

    companion object {
        private const val MASK = 0xffffffffL
        private const val BASE = 0x1_0000_0000L
        val ZERO = UInt256(LongArray(8))
        private val SMALL_ONE = fromSmall(1)
        val MAX = UInt256(LongArray(8) { MASK })
        val MAINNET_POW_LIMIT = fromHex("00000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffff")

        fun fromSmall(value: Long): UInt256 {
            if (value !in 0..MASK) throw NamecoinSpvException("integer does not fit one limb")
            return UInt256(LongArray(8).also { it[0] = value })
        }

        fun fromHex(hex: String): UInt256 {
            if (hex.length != 64) throw NamecoinSpvException("256-bit value must have 64 hex characters")
            val bytes = hex.spvHexToByteArray()
            return fromBigEndian(bytes)
        }

        /** Numeric PoW comparison consumes the big-endian DISPLAY hash, not internal hash bytes. */
        fun fromBigEndian(bytes: ByteArray): UInt256 {
            if (bytes.size != 32) throw NamecoinSpvException("256-bit value must have 32 bytes")
            val limbs = LongArray(8)
            for (index in bytes.indices) {
                val limb = (bytes.size - 1 - index) / 4
                val shift = ((bytes.size - 1 - index) % 4) * 8
                limbs[limb] = limbs[limb] or ((bytes[index].toLong() and 0xff) shl shift)
            }
            return UInt256(limbs)
        }

        data class CompactTarget(
            val value: UInt256,
            val negative: Boolean,
            val overflow: Boolean,
        )

        fun fromCompact(bits: Long): CompactTarget {
            if (bits !in 0..MASK) throw NamecoinSpvException("invalid compact target")
            val size = (bits ushr 24).toInt()
            var word = bits and 0x007fffffL
            val negative = word != 0L && bits and 0x00800000L != 0L
            val overflow = word != 0L && (size > 34 || (word > 0xff && size > 33) || (word > 0xffff && size > 32))
            val value =
                if (size <= 3) {
                    word = word ushr (8 * (3 - size))
                    fromSmall(word)
                } else if (size > 34) {
                    ZERO
                } else {
                    var result = fromSmall(word)
                    repeat(size - 3) {
                        result = result.multiplyTimespan(256)
                    }
                    result
                }
            return CompactTarget(value, negative, overflow)
        }

        fun checkedTarget(bits: Long): UInt256 {
            val compact = fromCompact(bits)
            if (compact.negative || compact.overflow || compact.value.isZero() || compact.value > MAINNET_POW_LIMIT) {
                throw NamecoinSpvException("invalid proof-of-work target")
            }
            return compact.value
        }

        /** Core GetBitsProof: (~target / (target + 1)) + 1. */
        fun work(bits: Long): UInt256 {
            val target = checkedTarget(bits)
            return MAX.subtract(target).divide(target.add(SMALL_ONE)).add(SMALL_ONE)
        }
    }
}
