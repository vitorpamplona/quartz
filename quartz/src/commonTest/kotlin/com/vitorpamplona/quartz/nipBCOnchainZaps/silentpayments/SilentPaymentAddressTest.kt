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
package com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SilentPaymentAddressTest {
    private val vector =
        Bip352Vectors.cases
            .first()
            .recipients
            .first()
    private val scan = vector.scanKey.hexToByteArray()
    private val spend = vector.spendKey.hexToByteArray()

    private fun encode(
        version: Int,
        payload: ByteArray,
        hrp: String = "sp",
        encoding: Bech32.Encoding = Bech32.Encoding.Bech32m,
    ): String {
        val data = ArrayList<Byte>()
        data.add(version.toByte())
        data.addAll(Bech32.eight2five(payload))
        return Bech32.encode(hrp, data, encoding)
    }

    @Test
    fun encodesAndParsesTheBipsAddress() {
        assertEquals(vector.address, SilentPaymentAddress.encode(scan, spend))
        val parsed = SilentPaymentAddress.parse(vector.address)
        assertEquals(0, parsed.version)
        assertEquals(vector.scanKey, parsed.scanKey.toHexKey())
        assertEquals(vector.spendKey, parsed.spendKey.toHexKey())
    }

    @Test
    fun takesUppercaseAndSurroundingWhitespace() {
        assertEquals(vector.address, SilentPaymentAddress.parse("  " + vector.address.uppercase() + "\n").address)
    }

    @Test
    fun refusesMixedCase() {
        val mixed = vector.address.take(10).uppercase() + vector.address.drop(10)
        assertFailsWith<IllegalArgumentException> { SilentPaymentAddress.parse(mixed) }
    }

    @Test
    fun refusesTestnetAndOtherPrefixes() {
        val testnet = encode(0, scan + spend, hrp = "tsp")
        assertEquals(
            "not a mainnet silent payment address",
            assertFailsWith<IllegalArgumentException> { SilentPaymentAddress.parse(testnet) }.message,
        )
        assertNull(SilentPaymentAddress.parseOrNull("bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"))
        assertNull(SilentPaymentAddress.parseOrNull(""))
    }

    @Test
    fun refusesABadChecksumAndBech32() {
        val last = vector.address.last()
        val flipped = vector.address.dropLast(1) + (if (last == 'q') 'p' else 'q')
        assertNull(SilentPaymentAddress.parseOrNull(flipped))
        assertNull(SilentPaymentAddress.parseOrNull(encode(0, scan + spend, encoding = Bech32.Encoding.Bech32)))
    }

    @Test
    fun readsTheFirstTwoKeysOfAFutureVersion() {
        val future = SilentPaymentAddress.parse(encode(1, scan + spend + ByteArray(10) { 7 }))
        assertEquals(1, future.version)
        assertEquals(vector.scanKey, future.scanKey.toHexKey())
        assertEquals(vector.spendKey, future.spendKey.toHexKey())
    }

    @Test
    fun refusesVersion31AndPayloadsOfTheWrongSize() {
        assertNull(SilentPaymentAddress.parseOrNull(encode(31, scan + spend)))
        assertNull(SilentPaymentAddress.parseOrNull(encode(0, scan + spend + byteArrayOf(1))))
        assertNull(SilentPaymentAddress.parseOrNull(encode(0, scan)))
        assertNull(SilentPaymentAddress.parseOrNull(encode(1, scan + spend.copyOf(32))))
    }

    @Test
    fun refusesKeysOffTheCurve() {
        // x = 5 has no point on secp256k1.
        val offCurve =
            ByteArray(33).also {
                it[0] = 0x02
                it[32] = 5
            }
        assertNull(SilentPaymentAddress.parseOrNull(encode(0, scan + offCurve)))
        val badPrefix = spend.copyOf().also { it[0] = 0x04 }
        assertNull(SilentPaymentAddress.parseOrNull(encode(0, badPrefix + scan)))
    }

    @Test
    fun refusesAddressesPastTheLengthCap() {
        val long = encode(1, scan + spend + ByteArray(700))
        assertEquals(true, long.length > SilentPaymentAddress.MAX_LENGTH)
        assertNull(SilentPaymentAddress.parseOrNull(long))
    }
}
