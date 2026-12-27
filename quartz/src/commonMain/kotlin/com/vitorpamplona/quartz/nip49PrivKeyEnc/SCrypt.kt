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
package com.vitorpamplona.quartz.nip49PrivKeyEnc

import com.vitorpamplona.crypto.mac.MacInstance
import com.vitorpamplona.quartz.nip49PrivKeyEnc.PBKDF.pbkdf2

/**
 * An implementation of the [](http://www.tarsnap.com/scrypt/scrypt.pdf)scrypt
 * key derivation function. This class will attempt to load a native library
 * containing the optimized C implementation from
 * [http://www.tarsnap.com/scrypt.html<a> and
 * fall back to the pure Java version if that fails.
 *
 * @author Will Glozer
</a>](http://www.tarsnap.com/scrypt.html) */
@Suppress("DEPRECATION") // Its old steps, kept until 3.0.0, call each other.
object SCrypt {
    /**
     * Implementation of the [](http://www.tarsnap.com/scrypt/scrypt.pdf)scrypt KDF.
     *
     * @param passwd    Password.
     * @param salt      Salt.
     * @param n         CPU cost parameter.
     * @param r         Memory cost parameter.
     * @param p         Parallelization parameter.
     * @param dkLen     Intended length of the derived key.
     *
     * @return The derived key.
     */
    fun scrypt(
        passwd: ByteArray,
        salt: ByteArray,
        n: Int,
        r: Int,
        p: Int,
        dkLen: Int,
    ): ByteArray = scryptJ(passwd, salt, n, r, p, dkLen)

    /**
     * Pure Java implementation of the [](http://www.tarsnap.com/scrypt/scrypt.pdf)scrypt KDF.
     *
     * @param passwd    Password.
     * @param salt      Salt.
     * @param n         CPU cost parameter.
     * @param r         Memory cost parameter.
     * @param p         Parallelization parameter.
     * @param dkLen     Intended length of the derived key.
     *
     * @return The derived key.
     */
    fun scryptJ(
        passwd: ByteArray,
        salt: ByteArray,
        n: Int,
        r: Int,
        p: Int,
        dkLen: Int,
    ): ByteArray {
        require(!(n < 2 || (n and (n - 1)) != 0)) { "N must be a power of 2 greater than 1" }

        require(n <= Int.MAX_VALUE / 128 / r) { "Parameter N is too large" }
        require(r <= Int.MAX_VALUE / 128 / p) { "Parameter r is too large" }

        val mac = MacInstance("HmacSHA256", passwd)

        val deskKey = ByteArray(dkLen)
        val bArray = ByteArray(128 * r * p)

        pbkdf2(mac, salt, 1, bArray, p * 128 * r)

        val words = 32 * r
        val x = IntArray(words)
        val y = IntArray(words)
        val v = IntArray(words * n)
        for (block in 0 until p) {
            val offset = block * 128 * r
            for (i in 0 until words) x[i] = readIntLE(bArray, offset + i * 4)
            mix(x, y, v, n)
            for (i in 0 until words) writeIntLE(x[i], bArray, offset + i * 4)
        }

        pbkdf2(mac, bArray, 1, deskKey, dkLen)

        return deskKey
    }

    /** scryptROMix on 32-bit words, so nothing between the first and the last step touches bytes. */
    private fun mix(
        x: IntArray,
        y: IntArray,
        v: IntArray,
        n: Int,
    ) {
        val words = x.size
        // An even number of block mixes, each from one array into the other, ends back in x.
        var i = 0
        while (i < n) {
            x.copyInto(v, i * words)
            blockMix(x, y)
            y.copyInto(v, (i + 1) * words)
            blockMix(y, x)
            i += 2
        }
        i = 0
        while (i < n) {
            xorFrom(v, (x[words - 16] and (n - 1)) * words, x)
            blockMix(x, y)
            xorFrom(v, (y[words - 16] and (n - 1)) * words, y)
            blockMix(y, x)
            i += 2
        }
    }

    private fun xorFrom(
        source: IntArray,
        offset: Int,
        target: IntArray,
    ) {
        for (i in target.indices) target[i] = target[i] xor source[offset + i]
    }

    /** Even 64-byte blocks go to the first half of [output], odd ones to the second. */
    private fun blockMix(
        input: IntArray,
        output: IntArray,
    ) {
        val half = input.size / 2
        salsa(input, input.size - 16, input, 0, output, 0)
        var previous = 0
        var block = 1
        while (block * 16 < input.size) {
            val next = (block / 2) * 16 + if (block % 2 == 0) 0 else half
            salsa(output, previous, input, block * 16, output, next)
            previous = next
            block++
        }
    }

    /** Salsa20/8 of the 16 words at [a] xor those at [b]. */
    private fun salsa(
        aArray: IntArray,
        a: Int,
        bArray: IntArray,
        b: Int,
        output: IntArray,
        o: Int,
    ) {
        val j0 = aArray[a + 0] xor bArray[b + 0]
        val j1 = aArray[a + 1] xor bArray[b + 1]
        val j2 = aArray[a + 2] xor bArray[b + 2]
        val j3 = aArray[a + 3] xor bArray[b + 3]
        val j4 = aArray[a + 4] xor bArray[b + 4]
        val j5 = aArray[a + 5] xor bArray[b + 5]
        val j6 = aArray[a + 6] xor bArray[b + 6]
        val j7 = aArray[a + 7] xor bArray[b + 7]
        val j8 = aArray[a + 8] xor bArray[b + 8]
        val j9 = aArray[a + 9] xor bArray[b + 9]
        val j10 = aArray[a + 10] xor bArray[b + 10]
        val j11 = aArray[a + 11] xor bArray[b + 11]
        val j12 = aArray[a + 12] xor bArray[b + 12]
        val j13 = aArray[a + 13] xor bArray[b + 13]
        val j14 = aArray[a + 14] xor bArray[b + 14]
        val j15 = aArray[a + 15] xor bArray[b + 15]
        var x0 = j0
        var x1 = j1
        var x2 = j2
        var x3 = j3
        var x4 = j4
        var x5 = j5
        var x6 = j6
        var x7 = j7
        var x8 = j8
        var x9 = j9
        var x10 = j10
        var x11 = j11
        var x12 = j12
        var x13 = j13
        var x14 = j14
        var x15 = j15
        var round = 0
        while (round < 4) {
            x4 = x4 xor (x0 + x12).rotateLeft(7)
            x8 = x8 xor (x4 + x0).rotateLeft(9)
            x12 = x12 xor (x8 + x4).rotateLeft(13)
            x0 = x0 xor (x12 + x8).rotateLeft(18)
            x9 = x9 xor (x5 + x1).rotateLeft(7)
            x13 = x13 xor (x9 + x5).rotateLeft(9)
            x1 = x1 xor (x13 + x9).rotateLeft(13)
            x5 = x5 xor (x1 + x13).rotateLeft(18)
            x14 = x14 xor (x10 + x6).rotateLeft(7)
            x2 = x2 xor (x14 + x10).rotateLeft(9)
            x6 = x6 xor (x2 + x14).rotateLeft(13)
            x10 = x10 xor (x6 + x2).rotateLeft(18)
            x3 = x3 xor (x15 + x11).rotateLeft(7)
            x7 = x7 xor (x3 + x15).rotateLeft(9)
            x11 = x11 xor (x7 + x3).rotateLeft(13)
            x15 = x15 xor (x11 + x7).rotateLeft(18)
            x1 = x1 xor (x0 + x3).rotateLeft(7)
            x2 = x2 xor (x1 + x0).rotateLeft(9)
            x3 = x3 xor (x2 + x1).rotateLeft(13)
            x0 = x0 xor (x3 + x2).rotateLeft(18)
            x6 = x6 xor (x5 + x4).rotateLeft(7)
            x7 = x7 xor (x6 + x5).rotateLeft(9)
            x4 = x4 xor (x7 + x6).rotateLeft(13)
            x5 = x5 xor (x4 + x7).rotateLeft(18)
            x11 = x11 xor (x10 + x9).rotateLeft(7)
            x8 = x8 xor (x11 + x10).rotateLeft(9)
            x9 = x9 xor (x8 + x11).rotateLeft(13)
            x10 = x10 xor (x9 + x8).rotateLeft(18)
            x12 = x12 xor (x15 + x14).rotateLeft(7)
            x13 = x13 xor (x12 + x15).rotateLeft(9)
            x14 = x14 xor (x13 + x12).rotateLeft(13)
            x15 = x15 xor (x14 + x13).rotateLeft(18)
            round++
        }
        output[o + 0] = x0 + j0
        output[o + 1] = x1 + j1
        output[o + 2] = x2 + j2
        output[o + 3] = x3 + j3
        output[o + 4] = x4 + j4
        output[o + 5] = x5 + j5
        output[o + 6] = x6 + j6
        output[o + 7] = x7 + j7
        output[o + 8] = x8 + j8
        output[o + 9] = x9 + j9
        output[o + 10] = x10 + j10
        output[o + 11] = x11 + j11
        output[o + 12] = x12 + j12
        output[o + 13] = x13 + j13
        output[o + 14] = x14 + j14
        output[o + 15] = x15 + j15
    }

    private fun readIntLE(
        bytes: ByteArray,
        at: Int,
    ): Int =
        (bytes[at].toInt() and 0xff) or
            ((bytes[at + 1].toInt() and 0xff) shl 8) or
            ((bytes[at + 2].toInt() and 0xff) shl 16) or
            ((bytes[at + 3].toInt() and 0xff) shl 24)

    private fun writeIntLE(
        value: Int,
        bytes: ByteArray,
        at: Int,
    ) {
        bytes[at] = value.toByte()
        bytes[at + 1] = (value ushr 8).toByte()
        bytes[at + 2] = (value ushr 16).toByte()
        bytes[at + 3] = (value ushr 24).toByte()
    }

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun smix(
        bArray: ByteArray,
        biArray: Int,
        r: Int,
        n: Int,
        vArray: ByteArray,
        xyArray: ByteArray,
    ) {
        val xIndex = 0
        val yIndex = 128 * r
        var i: Int

        // System.arraycopy(bArray, biArray, xyArray, xIndex, 128 * r)
        bArray.copyInto(xyArray, xIndex, biArray, biArray + (128 * r))

        i = 0
        while (i < n) {
            // System.arraycopy(xyArray, xIndex, vArray, i * (128 * r), 128 * r)
            xyArray.copyInto(vArray, i * (128 * r), xIndex, xIndex + (128 * r))
            blockmixSalsa8(xyArray, xIndex, yIndex, r)
            i++
        }

        i = 0
        while (i < n) {
            val j = integerify(xyArray, xIndex, r) and (n - 1)
            blockxor(vArray, j * (128 * r), xyArray, xIndex, 128 * r)
            blockmixSalsa8(xyArray, xIndex, yIndex, r)
            i++
        }

        // System.arraycopy(xyArray, xIndex, bArray, biArray, 128 * r)
        xyArray.copyInto(bArray, biArray, xIndex, xIndex + (128 * r))
    }

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun blockmixSalsa8(
        byArray: ByteArray,
        biArray: Int,
        yi: Int,
        r: Int,
    ) {
        val xArray = ByteArray(64)
        var i: Int

        // System.arraycopy(byArray, biArray + (2 * r - 1) * 64, xArray, 0, 64)
        val srcPos = biArray + (2 * r - 1) * 64
        byArray.copyInto(xArray, 0, srcPos, srcPos + 64)

        i = 0
        while (i < 2 * r) {
            blockxor(byArray, i * 64, xArray, 0, 64)
            salsa20x8(xArray)
            // System.arraycopy(xArray, 0, byArray, yi + (i * 64), 64)
            xArray.copyInto(byArray, yi + (i * 64), 0, 64)
            i++
        }

        i = 0
        while (i < r) {
            // System.arraycopy(byArray, yi + (i * 2) * 64, byArray, biArray + (i * 64), 64)
            val startIndex = yi + (i * 2) * 64
            byArray.copyInto(byArray, biArray + (i * 64), startIndex, startIndex + 64)
            i++
        }

        i = 0
        while (i < r) {
            // System.arraycopy(byArray, yi + (i * 2 + 1) * 64, byArray, biArray + (i + r) * 64, 64)
            val startIndex = yi + (i * 2 + 1) * 64
            byArray.copyInto(byArray, biArray + (i + r) * 64, startIndex, startIndex + 64)
            i++
        }
    }

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun rotate(
        a: Int,
        b: Int,
    ): Int = (a shl b) or (a ushr (32 - b))

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun salsa20x8(bArray: ByteArray) {
        val b32 = IntArray(16)
        val x = IntArray(16)
        var i: Int

        i = 0
        while (i < 16) {
            b32[i] = (bArray[i * 4 + 0].toInt() and 0xff) shl 0
            b32[i] = b32[i] or ((bArray[i * 4 + 1].toInt() and 0xff) shl 8)
            b32[i] = b32[i] or ((bArray[i * 4 + 2].toInt() and 0xff) shl 16)
            b32[i] = b32[i] or ((bArray[i * 4 + 3].toInt() and 0xff) shl 24)
            i++
        }

        // System.arraycopy(b32, 0, x, 0, 16)
        b32.copyInto(x, 0, 0, 16)

        i = 8
        while (i > 0) {
            x[4] = x[4] xor rotate(x[0] + x[12], 7)
            x[8] = x[8] xor rotate(x[4] + x[0], 9)
            x[12] = x[12] xor rotate(x[8] + x[4], 13)
            x[0] = x[0] xor rotate(x[12] + x[8], 18)
            x[9] = x[9] xor rotate(x[5] + x[1], 7)
            x[13] = x[13] xor rotate(x[9] + x[5], 9)
            x[1] = x[1] xor rotate(x[13] + x[9], 13)
            x[5] = x[5] xor rotate(x[1] + x[13], 18)
            x[14] = x[14] xor rotate(x[10] + x[6], 7)
            x[2] = x[2] xor rotate(x[14] + x[10], 9)
            x[6] = x[6] xor rotate(x[2] + x[14], 13)
            x[10] = x[10] xor rotate(x[6] + x[2], 18)
            x[3] = x[3] xor rotate(x[15] + x[11], 7)
            x[7] = x[7] xor rotate(x[3] + x[15], 9)
            x[11] = x[11] xor rotate(x[7] + x[3], 13)
            x[15] = x[15] xor rotate(x[11] + x[7], 18)
            x[1] = x[1] xor rotate(x[0] + x[3], 7)
            x[2] = x[2] xor rotate(x[1] + x[0], 9)
            x[3] = x[3] xor rotate(x[2] + x[1], 13)
            x[0] = x[0] xor rotate(x[3] + x[2], 18)
            x[6] = x[6] xor rotate(x[5] + x[4], 7)
            x[7] = x[7] xor rotate(x[6] + x[5], 9)
            x[4] = x[4] xor rotate(x[7] + x[6], 13)
            x[5] = x[5] xor rotate(x[4] + x[7], 18)
            x[11] = x[11] xor rotate(x[10] + x[9], 7)
            x[8] = x[8] xor rotate(x[11] + x[10], 9)
            x[9] = x[9] xor rotate(x[8] + x[11], 13)
            x[10] = x[10] xor rotate(x[9] + x[8], 18)
            x[12] = x[12] xor rotate(x[15] + x[14], 7)
            x[13] = x[13] xor rotate(x[12] + x[15], 9)
            x[14] = x[14] xor rotate(x[13] + x[12], 13)
            x[15] = x[15] xor rotate(x[14] + x[13], 18)
            i -= 2
        }

        i = 0
        while (i < 16) {
            b32[i] = x[i] + b32[i]
            ++i
        }

        i = 0
        while (i < 16) {
            bArray[i * 4 + 0] = (b32[i] shr 0 and 0xff).toByte()
            bArray[i * 4 + 1] = (b32[i] shr 8 and 0xff).toByte()
            bArray[i * 4 + 2] = (b32[i] shr 16 and 0xff).toByte()
            bArray[i * 4 + 3] = (b32[i] shr 24 and 0xff).toByte()
            i++
        }
    }

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun blockxor(
        sArray: ByteArray,
        si: Int,
        dArray: ByteArray,
        di: Int,
        len: Int,
    ) {
        for (i in 0..<len) {
            dArray[di + i] = (dArray[di + i].toInt() xor sArray[si + i].toInt()).toByte()
        }
    }

    @Deprecated("A step of scrypt that nothing uses any more: call scrypt instead. Removed in 3.0.0.")
    fun integerify(
        bArray: ByteArray,
        bi: Int,
        r: Int,
    ): Int {
        var bIndex = bi
        var n: Int

        bIndex += (2 * r - 1) * 64

        n = (bArray[bIndex + 0].toInt() and 0xff) shl 0
        n = n or ((bArray[bIndex + 1].toInt() and 0xff) shl 8)
        n = n or ((bArray[bIndex + 2].toInt() and 0xff) shl 16)
        n = n or ((bArray[bIndex + 3].toInt() and 0xff) shl 24)

        return n
    }
}
