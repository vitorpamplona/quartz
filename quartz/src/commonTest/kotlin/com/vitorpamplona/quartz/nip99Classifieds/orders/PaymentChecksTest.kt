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
package com.vitorpamplona.quartz.nip99Classifieds.orders

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.lightning.TestInvoices
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What must stop a buyer from paying, and a merchant from believing a receipt. */
class PaymentChecksTest {
    private val merchant = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
    private val buyer = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val preimage = ByteArray(32) { (it + 1).toByte() }
    private val hash = sha256(preimage)
    private val asked = 1_786_953_600L

    private fun invoice(
        hrp: String = "lnbc210u",
        expirySeconds: Long? = 600,
    ) = TestInvoices.of(hrp, hash, asked, expirySeconds)

    private fun request(
        option: PaymentOptionTag,
        expiresAt: Long? = asked + 900,
    ) = RumorAssembler.assembleRumor(merchant, PaymentRequestEvent.build(PTag(buyer), "o1", 21_000, listOf(option), expiresAt, createdAt = asked))

    private fun problems(
        request: String,
        now: Long = asked + 1,
        expiresAt: Long? = asked + 900,
    ): Set<PaymentProblem> {
        val option = PaymentOptionTag(PaymentMedium.LIGHTNING, request)
        return request(option, expiresAt).optionProblems(option, now)
    }

    @Test
    fun anInvoiceForTheExactAmountIsPayable() {
        assertEquals(emptySet(), problems(invoice()))
        assertEquals(emptySet(), problems("lightning:" + invoice()))
        assertEquals(emptySet(), problems(invoice().uppercase()))
        assertEquals(emptySet(), problems(invoice("lnbc")), "the payer gives an open invoice its amount")
    }

    @Test
    fun anythingElseIsNot() {
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), problems(invoice("lnbc211u")))
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), problems(invoice("lnbc210000010p")), "one millisat more")
        assertEquals(setOf(PaymentProblem.WRONG_NETWORK), problems(invoice("lntb210u")))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), problems(invoice().dropLast(1) + if (invoice().endsWith("q")) "p" else "q"))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), problems("lnbc210u1..."))
    }

    @Test
    fun theEarlierOfTheTwoExpiriesWins() {
        assertEquals(setOf(PaymentProblem.EXPIRED), problems(invoice(), now = asked + 600))
        assertEquals(setOf(PaymentProblem.EXPIRED), problems(invoice(expirySeconds = 5000), now = asked + 900))
        assertEquals(setOf(PaymentProblem.EXPIRED), problems(invoice(expirySeconds = null), now = asked + 3600, expiresAt = null), "an invoice that says nothing lasts an hour")
        val option = PaymentOptionTag(PaymentMedium.LIGHTNING, invoice())
        assertEquals(asked + 600, request(option).expiresAt(option))
        assertEquals(asked + 300, request(option, asked + 300).expiresAt(option))
    }

    @Test
    fun aLightningAddressIsADestination() {
        val option = PaymentOptionTag(PaymentMedium.LIGHTNING, "shop@example.com")
        assertEquals("shop@example.com", option.lightningAddress())
        assertNull(option.bolt11())
        assertEquals("lnd@example.com", PaymentOptionTag("lightning", "lnd@example.com").lightningAddress())
        assertNull(PaymentOptionTag("lightning", "lnd@example.com").bolt11())
        assertEquals(emptySet(), request(option).optionProblems(option, asked + 1))
        assertEquals(setOf(PaymentProblem.EXPIRED), request(option).optionProblems(option, asked + 900))
        assertEquals("lno1abc", PaymentOptionTag("lightning", "lno1abc").bolt12Offer())
        assertNull(PaymentOptionTag("bitcoin", invoice()).bolt11())
    }

    @Test
    fun aPreimageProvesItsOwnInvoiceOnly() {
        fun check(
            reference: String,
            proof: String?,
        ): Set<PaymentProblem> {
            val tag = PaymentProofTag(PaymentMedium.LIGHTNING, reference, proof)
            return RumorAssembler.assembleRumor(buyer, PaymentReceiptEvent.build(PTag(merchant), "o1", 21_000, listOf(tag))).proofProblems(tag, 21_000)
        }
        // A receipt long after the invoice ended still proves the payment.
        assertEquals(emptySet(), check(invoice(), preimage.toHexKey()))
        assertEquals(emptySet(), check(invoice(), preimage.toHexKey().uppercase()))
        assertEquals(setOf(PaymentProblem.PREIMAGE_DIFFERS), check(invoice(), hash.toHexKey()))
        assertEquals(setOf(PaymentProblem.PREIMAGE_DIFFERS), check(invoice(), "not hex"))
        assertEquals(setOf(PaymentProblem.PREIMAGE_DIFFERS), check(invoice(), preimage.toHexKey() + "00"))
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), check(invoice("lnbc1u"), preimage.toHexKey()))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), check("shop@example.com", preimage.toHexKey()))
        assertEquals(setOf(PaymentProblem.NO_PROOF), check(invoice(), null))
    }

    @Test
    fun theSamePaymentHasOneIdentity() {
        val first = PaymentProofTag(PaymentMedium.LIGHTNING, invoice(), preimage.toHexKey())
        assertEquals(first.identity(), PaymentProofTag(PaymentMedium.LIGHTNING, "", preimage.toHexKey().uppercase()).identity())
        assertNotEquals(PaymentProofTag(PaymentMedium.ECASH, "m", "cashuA").identity(), PaymentProofTag(PaymentMedium.ECASH, "m", "cashua").identity())
    }

    @Test
    fun aHugeValueIsAnAnswerNotACrash() {
        val long = 100_000
        val hostile =
            listOf(
                "x@a" + ".a".repeat(long),
                "x".repeat(long) + "@a.com",
                "x@" + "a".repeat(long),
                "x@a:" + "1".repeat(long),
                "@".repeat(long),
                "ln" + "bc1".repeat(long),
                "lnbc" + "9".repeat(long) + "1" + "q".repeat(200),
                "lno1" + "q".repeat(long),
                "lnurl1" + "q".repeat(long),
                " ".repeat(long) + "x",
            )
        for (value in hostile) {
            val option = PaymentOptionTag(PaymentMedium.LIGHTNING, value)
            assertNull(option.lightningAddress(), value.take(20))
            assertNull(option.invoice(), value.take(20))
            assertNotEquals(emptySet(), problems(value), value.take(20))
            for (medium in PaymentMedium.entries) {
                request(PaymentOptionTag(medium, value)).optionProblems(PaymentOptionTag(medium, value), asked)
                PaymentProofTag(medium, value, value).identity()
                PaymentProofTag(medium, value, null).identity()
            }
        }
    }

    @Test
    fun anInvoiceWithTwoPaymentHashesIsNeitherPayableNorProof() {
        val first = ByteArray(32) { 9 }
        val invoice = TestInvoices.of("lnbc210u", sha256(first), asked, 600, extraFields = listOf(1 to Bech32.eight2five(hash).map { it.toInt() }))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), problems(invoice))
        for (secret in listOf(first, preimage)) {
            val proof = PaymentProofTag(PaymentMedium.LIGHTNING, invoice, secret.toHexKey())
            val receipt = RumorAssembler.assembleRumor(buyer, PaymentReceiptEvent.build(PTag(merchant), "o1", 21_000, listOf(proof)))
            assertEquals(setOf(PaymentProblem.INVALID_INVOICE), receipt.proofProblems(proof, 21_000))
        }
    }

    @Test
    fun readsALightningAddress() {
        fun read(value: String) = PaymentOptionTag(PaymentMedium.LIGHTNING, value).lightningAddress()
        for (good in listOf("ada@example.com", "a.b+c_d-e@sub.example.com", "ada@localhost:8080", "ADA@Example.com")) assertEquals(good, read(good))
        assertEquals("ada@example.com", read("lightning:ada@example.com"))
        for (bad in listOf("@example.com", "ada@", "ada@example..com", "ada@.com", "ada@example.com.", "a@b@c.com", "ada@example.com:", "ada@example.com:123456", "ada@example.com:80:80", "ada@example.com/x", "a da@example.com", "ada")) {
            assertNull(read(bad), bad)
        }
    }

    @Test
    fun aCashuTokenIsTheSameWithItsScheme() {
        val bare = PaymentProofTag(PaymentMedium.ECASH, "https://mint.example", "cashuBo2Ft").identity()
        for (spelled in listOf("cashu:cashuBo2Ft", "CASHU:cashuBo2Ft", "cashu://cashuBo2Ft", " cashu:cashuBo2Ft ")) {
            assertEquals(bare, PaymentProofTag(PaymentMedium.ECASH, "https://mint.example", spelled).identity(), spelled)
        }
        assertNotEquals(bare, PaymentProofTag(PaymentMedium.ECASH, "https://mint.example", "cashubo2ft").identity())
    }

    @Test
    fun aMessageToABadKeyIsBetweenNobodyHoweverOftenItIsAsked() {
        for (bad in listOf(buyer.uppercase(), buyer.dropLast(1), "", "x".repeat(64))) {
            val message = OrderStatusEvent("11".repeat(32), merchant, asked, arrayOf(arrayOf("p", bad), arrayOf("order", "o1"), arrayOf("type", "3")), "", "")
            repeat(2) {
                assertNull(message.recipient(), bad)
                assertFalse(message.isBetweenPartiesOf(OrderKey(bad, merchant, "o1")), bad)
            }
        }
        val good = OrderStatusEvent("11".repeat(32), merchant, asked, arrayOf(arrayOf("p", buyer), arrayOf("order", "o1"), arrayOf("type", "3")), "", "")
        repeat(2) {
            assertEquals(buyer, good.recipient())
            assertTrue(good.isBetweenPartiesOf(OrderKey(buyer, merchant, "o1")))
            assertFalse(good.isBetweenPartiesOf(OrderKey(buyer, merchant, "o2")))
        }
    }
}
