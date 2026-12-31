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
package com.vitorpamplona.quartz.lightning

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Builds invoices with a chosen payment hash: valid checksums, a signature of zeros. */
object TestInvoices {
    fun of(
        hrp: String,
        paymentHash: ByteArray,
        timestamp: Long,
        expirySeconds: Long? = null,
        expiryGroups: List<Int>? = expirySeconds?.let { seconds -> (3 downTo 0).map { ((seconds shr (5 * it)) and 31).toInt() } },
        extraFields: List<Pair<Int, List<Int>>> = emptyList(),
    ): String {
        val data = ArrayList<Byte>()
        for (i in 6 downTo 0) data.add(((timestamp shr (5 * i)) and 31).toByte())
        data.add(1) // p
        data.add(1) // 52 = 1 * 32 + 20
        data.add(20)
        data.addAll(Bech32.eight2five(paymentHash))
        if (expiryGroups != null) {
            data.add(6) // x
            data.add(0)
            data.add(expiryGroups.size.toByte())
            expiryGroups.forEach { data.add(it.toByte()) }
        }
        for ((type, groups) in extraFields) {
            data.add(type.toByte())
            data.add((groups.size / 32).toByte())
            data.add((groups.size % 32).toByte())
            groups.forEach { data.add(it.toByte()) }
        }
        repeat(104) { data.add(0) }
        return Bech32.encode(hrp, data, Bech32.Encoding.Bech32)
    }
}

/** What a payer reads from an invoice before paying it, on the BOLT-11 examples and hostile ones. */
class Bolt11InvoiceTest {
    private val hash = "0001020304050607080900010203040506070809000102030405060708090102"
    private val donation = LnInvoiceDetailsTest().donation
    private val coffee = LnInvoiceDetailsTest().coffee

    @Test
    fun readsTheSpecExamples() {
        val free = assertNotNull(LnInvoiceUtil.parseInvoice(donation))
        assertEquals(Bolt11Network.BITCOIN, free.network)
        assertNull(free.amountMsat)
        assertEquals(hash, free.paymentHash)
        assertEquals(1496314658L + 3600L, free.expiresAt())

        val priced = assertNotNull(LnInvoiceUtil.parseInvoice(coffee.uppercase()))
        assertEquals(250_000_000L, priced.amountMsat)
        assertEquals(hash, priced.paymentHash)
        assertEquals("1 cup coffee", priced.description)
        assertEquals(1496314658L + 60L, priced.expiresAt())
    }

    @Test
    fun readsEveryAmountUnitAndNetwork() {
        fun parse(hrp: String) = LnInvoiceUtil.parseInvoice(TestInvoices.of(hrp, hash.hexToByteArray(), 1_700_000_000L))
        assertEquals(200_000_000_000L, parse("lnbc2")!!.amountMsat)
        assertEquals(2_000_000_000L, parse("lnbc20m")!!.amountMsat)
        assertEquals(100L, parse("lnbc1n")!!.amountMsat)
        assertEquals(1L, parse("lnbc10p")!!.amountMsat)
        assertEquals(Bolt11Network.REGTEST, parse("lnbcrt20m")!!.network)
        assertEquals(Bolt11Network.TESTNET, parse("lntb20m")!!.network)
        assertEquals(Bolt11Network.SIGNET, parse("lntbs20m")!!.network)
    }

    @Test
    fun refusesAnAmountThatIsNotOneInsteadOfLeavingItOpen() {
        fun parse(hrp: String) = LnInvoiceUtil.parseInvoice(TestInvoices.of(hrp, hash.hexToByteArray(), 1_700_000_000L))
        assertNull(parse("lnbc15p"), "a fraction of a millisat")
        assertNull(parse("lnbc02m"), "a leading zero")
        assertNull(parse("lnbc99999999"), "more than every bitcoin")
        assertNull(parse("lnbc99999999999999999999m"), "past a Long")
        assertNull(parse("lnbc20x"), "an unknown multiplier")
        assertNull(parse("lnxx20m"), "an unknown chain")
        assertNull(LnInvoiceUtil.parseInvoice("pay lnbc1notaninvoice"))
        assertNull(LnInvoiceUtil.parseInvoice(""))
        assertNull(LnInvoiceUtil.parseInvoice(coffee.dropLast(1) + "q"))
    }

    @Test
    fun theTestInvoicesCarryTheHashTheyAreGiven() {
        val chosen = sha256(ByteArray(32) { 7 })
        val invoice = LnInvoiceUtil.parseInvoice(TestInvoices.of("lnbc210u", chosen, 1_700_000_000L, 900))!!
        assertEquals(chosen.toHexKey(), invoice.paymentHash)
        assertEquals(1_700_000_900L, invoice.expiresAt())
        assertEquals(21_000_000L, invoice.amountMsat)
    }

    @Test
    fun aRepeatedFieldCountsOnce() {
        fun text(value: String) = 13 to Bech32.eight2five(value.encodeToByteArray()).map { it.toInt() }

        val invoice = TestInvoices.of("lnbc210u", hash.hexToByteArray(), 1_700_000_000L, 60, extraFields = listOf(text("coffee"), text("tea"), 6 to listOf(31, 31)))
        val details = assertNotNull(LnInvoiceUtil.parseDetails(invoice))
        assertEquals(60L, details.expirySeconds)
        assertEquals("coffee", details.description)
        val priced = assertNotNull(LnInvoiceUtil.parseInvoice(invoice))
        assertEquals(1_700_000_060L, priced.expiresAt())
        assertEquals("coffee", priced.description)
    }

    @Test
    fun anInvoiceWithTwoPaymentHashesIsNotPayable() {
        val other = 1 to Bech32.eight2five(ByteArray(32) { 9 }).map { it.toInt() }

        fun invoice(vararg fields: Pair<Int, List<Int>>) = TestInvoices.of("lnbc210u", hash.hexToByteArray(), 1_700_000_000L, 60, extraFields = fields.toList())
        assertNull(LnInvoiceUtil.parseInvoice(invoice(other)), "nobody can tell which one a wallet pays")
        assertNull(LnInvoiceUtil.parseInvoice(invoice(1 to Bech32.eight2five(hash.hexToByteArray()).map { it.toInt() })), "the same one twice")
        assertEquals(60L, LnInvoiceUtil.parseDetails(invoice(other))?.expirySeconds, "it can still be shown")
        val skipped = invoice(1 to List(51) { 1 }, 1 to List(53) { 1 }, 1 to emptyList())
        assertEquals(hash, LnInvoiceUtil.parseInvoice(skipped)?.paymentHash, "another length is not a payment hash")
    }

    @Test
    fun aHugeInvoiceIsAnAnswerNotACrash() {
        for (text in listOf("lnbc" + "9".repeat(100_000), "lnbc" + "9".repeat(100_000) + "1" + "q".repeat(200), "ln" + "bc1".repeat(50_000), "1".repeat(100_000))) {
            assertNull(LnInvoiceUtil.parseInvoice(text))
            assertNull(LnInvoiceUtil.parseDetails(text))
            LnInvoiceUtil.findInvoice(text)
        }
    }

    @Test
    fun anInvoiceNoQrCodeHoldsIsNotOne() {
        fun invoice(hints: Int) = TestInvoices.of("lnbc210u", hash.hexToByteArray(), 1_700_000_000L, extraFields = List(hints) { 3 to List(1000) { 1 } })
        assertNotNull(LnInvoiceUtil.parseInvoice(invoice(6)))
        assertNotNull(LnInvoiceUtil.parseDetails(invoice(6)))
        assertNull(LnInvoiceUtil.parseInvoice(invoice(7)))
        assertNull(LnInvoiceUtil.parseDetails(invoice(7)))
    }
}
