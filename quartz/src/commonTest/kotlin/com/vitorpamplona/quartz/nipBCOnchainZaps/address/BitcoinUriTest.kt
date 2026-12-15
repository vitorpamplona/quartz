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
package com.vitorpamplona.quartz.nipBCOnchainZaps.address

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BitcoinUriTest {
    private val genesis = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
    private val segwit = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"

    @Test
    fun parsesBip21Example() {
        val uri = BitcoinUri.parse("bitcoin:$genesis?amount=50&label=Luke-Jr&message=Donation%20for%20project%20xyz")
        assertEquals(genesis, uri.address?.address)
        assertEquals(5_000_000_000L, uri.amountSats)
        assertEquals("Luke-Jr", uri.label)
        assertEquals("Donation for project xyz", uri.message)
    }

    @Test
    fun parsesAFractionalAmountExactly() {
        assertEquals(2_030_000_000L, BitcoinUri.parse("bitcoin:$genesis?amount=20.3").amountSats)
        assertEquals(1L, BitcoinUri.parse("bitcoin:$segwit?amount=0.00000001").amountSats)
        assertEquals(50_000_000L, BitcoinUri.parse("bitcoin:$segwit?amount=.5").amountSats)
    }

    @Test
    fun refusesUnknownRequiredParametersButKeepsOptionalOnes() {
        assertFailsWith<IllegalArgumentException> {
            BitcoinUri.parse("bitcoin:$genesis?req-somethingyoudontunderstand=50&req-somethingelseyoudontget=999")
        }
        val uri = BitcoinUri.parse("bitcoin:$genesis?somethingyoudontunderstand=50&somethingelseyoudontget=999")
        assertEquals(mapOf("somethingyoudontunderstand" to "50", "somethingelseyoudontget" to "999"), uri.otherParams)
    }

    @Test
    fun acceptsTheUppercaseFormOfAQrCode() {
        val uri = BitcoinUri.parse("BITCOIN:BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4?amount=0.001")
        assertEquals(segwit, uri.address?.address)
        assertEquals(100_000L, uri.amountSats)
    }

    @Test
    fun acceptsTheDoubleSlashSomeWalletsWrite() {
        assertEquals(segwit, BitcoinUri.parse("bitcoin://$segwit").address?.address)
    }

    @Test
    fun keepsTheLightningFallbackOfAUnifiedQr() {
        val uri = BitcoinUri.parse("bitcoin:$segwit?amount=0.0001&lightning=LNBC10U1P3PJ257")
        assertEquals("LNBC10U1P3PJ257", uri.lightning)

        val lightningOnly = BitcoinUri.parse("bitcoin:?lightning=lnbc10u1p3pj257")
        assertNull(lightningOnly.address)
        assertNull(BitcoinUri.parseAddressOrUri("bitcoin:?lightning=lnbc10u1p3pj257"))
    }

    @Test
    fun refusesMalformedUris() {
        listOf(
            "bitcoin:",
            "bitcoin:notanaddress",
            "bitcoin:$segwit?amount=1e3",
            "bitcoin:$segwit?amount=-1",
            "bitcoin:$segwit?amount=0.000000001",
            "bitcoin:$segwit?amount=21000001",
            "bitcoin:$segwit?amount=1&amount=2",
            "bitcoin:$segwit?label=%E",
            "lightning:lnbc1",
            "$segwit?amount=1",
        ).forEach { assertNull(BitcoinUri.parseOrNull(it), it) }
    }

    @Test
    fun parseAddressOrUriTakesABareAddressOrAUri() {
        assertEquals(segwit, BitcoinUri.parseAddressOrUri(" $segwit ")?.address?.address)
        assertNull(BitcoinUri.parseAddressOrUri(" $segwit ")?.amountSats)
        assertEquals(1_000L, BitcoinUri.parseAddressOrUri("bitcoin:$genesis?amount=0.00001")?.amountSats)
        assertNull(BitcoinUri.parseAddressOrUri("npub1sg6plzptd64u62a878hep2kev88swjh3tw00gjsfl8f237lmu63q0uf63m"))
        assertNull(BitcoinUri.parseAddressOrUri(""))
    }

    @Test
    fun buildsAndRoundTripsLabelsWithSpacesAndEmoji() {
        val label = "Alice & Bob 🧡 50%"
        val built = BitcoinUri.build(segwit, amountSats = 123_456L, label = label)
        assertEquals("bitcoin:$segwit?amount=0.00123456&label=Alice%20%26%20Bob%20%F0%9F%A7%A1%2050%25", built)

        val parsed = BitcoinUri.parse(built)
        assertEquals(label, parsed.label)
        assertEquals(123_456L, parsed.amountSats)
        assertEquals(built, parsed.toUri())
    }

    @Test
    fun buildLeavesOutEmptyFields() {
        assertEquals("bitcoin:$segwit", BitcoinUri.build(segwit))
        assertEquals("bitcoin:$segwit", BitcoinUri.build(segwit, amountSats = 0L, label = " "))
    }

    @Test
    fun formatsBtcAmountsWithoutTrailingZeros() {
        assertEquals("0.001", BitcoinUri.formatBtcAmount(100_000L))
        assertEquals("1", BitcoinUri.formatBtcAmount(100_000_000L))
        assertEquals("0.00000001", BitcoinUri.formatBtcAmount(1L))
        assertEquals("20.3", BitcoinUri.formatBtcAmount(2_030_000_000L))
        assertEquals("21000000", BitcoinUri.formatBtcAmount(BitcoinUri.MAX_SATS))
    }

    private val silent = "sp1qqgste7k9hx0qftg6qmwlkqtwuy6cycyavzmzj85c6qdfhjdpdjtdgqjuexzk6murw56suy3e0rd2cgqvycxttddwsvgxe2usfpxumr70xc9pkqwv"

    @Test
    fun readsASilentPaymentBesideAFallbackAddress() {
        val uri = BitcoinUri.parse("bitcoin:$segwit?sp=$silent&amount=0.0001")
        assertEquals(segwit, uri.address?.address)
        assertEquals(silent, uri.silentPayment?.address)
        assertEquals(10_000L, uri.amountSats)
        assertEquals(uri, BitcoinUri.parse(uri.toUri()))
    }

    @Test
    fun readsASilentPaymentWithoutAFallback() {
        val uri = BitcoinUri.parse("bitcoin:?sp=$silent")
        assertNull(uri.address)
        assertEquals(silent, uri.silentPayment?.address)
        assertEquals(true, uri.hasOnchainDestination)

        val inPath = BitcoinUri.parse("BITCOIN:" + silent.uppercase())
        assertEquals(silent, inPath.silentPayment?.address)
        assertNull(inPath.address)
    }

    @Test
    fun takesABareSilentPaymentAddress() {
        val pasted = BitcoinUri.parseAddressOrUri("  $silent ")
        assertEquals(silent, pasted?.silentPayment?.address)
        assertNull(pasted?.address)
    }

    @Test
    fun refusesABrokenOrDoubledSilentPayment() {
        assertFailsWith<IllegalArgumentException> { BitcoinUri.parse("bitcoin:?sp=${silent.dropLast(1)}x") }
        assertFailsWith<IllegalArgumentException> { BitcoinUri.parse("bitcoin:$silent?sp=$silent") }
        assertNull(BitcoinUri.parseAddressOrUri("bitcoin:?sp=nope"))
    }

    @Test
    fun buildsALinkWithASilentPayment() {
        assertEquals("bitcoin:?sp=$silent", BitcoinUri.build(address = "", silentPayment = silent))
    }
}
