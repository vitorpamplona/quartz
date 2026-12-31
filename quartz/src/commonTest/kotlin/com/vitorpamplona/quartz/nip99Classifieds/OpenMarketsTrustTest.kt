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
package com.vitorpamplona.quartz.nip99Classifieds

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.lightning.TestInvoices
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip89AppHandlers.PlatformType
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.checkInvoice
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Values made to look checked, proven or signed when they are not. */
class OpenMarketsTrustTest {
    private val buyer = NostrSignerInternal(KeyPair())
    private val merchant = NostrSignerInternal(KeyPair())
    private val preimage = ByteArray(32) { 5 }
    private val asked = 1_786_953_600L
    private val bitcoin = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"

    private fun receipt(
        sats: Long,
        vararg proofs: PaymentProofTag,
    ) = RumorAssembler.assembleRumor(buyer, PaymentReceiptEvent.build(PTag(merchant.pubKey), "o", sats, proofs.toList()))

    private fun request(
        option: PaymentOptionTag,
        vararg extra: Array<String>,
        amount: Boolean = true,
    ): PaymentRequestEvent {
        val tags = PaymentRequestEvent.build(PTag(buyer.pubKey), "o", 100, listOf(option), createdAt = asked).tags
        return PaymentRequestEvent("11".repeat(32), merchant.pubKey, asked, tags.filter { amount || it[0] != "amount" }.toTypedArray() + extra, "", "")
    }

    @Test
    fun aReceiptWithNoMintNamedIsSent() =
        runTest {
            val template = PaymentReceiptEvent.build(PTag(merchant.pubKey), "o", 5, listOf(PaymentProofTag(PaymentMedium.ECASH, "", "cashuAbc")))
            val sent = NIP17Factory().createOrderNIP17(template, buyer)
            val wrap = sent.wraps.single { it.recipientPubKey() == merchant.pubKey }
            val read = assertIs<PaymentReceiptEvent>(assertIs<SealEvent>(wrap.unwrapThrowing(merchant)).unsealThrowing(merchant))
            assertEquals(sent.msg.id, read.id)
            assertEquals("cashuAbc", read.paymentProofs().single().proof)
        }

    @Test
    fun anInvoiceWithoutAnAmountProvesNone() {
        val proof = PaymentProofTag(PaymentMedium.LIGHTNING, TestInvoices.of("lnbc", sha256(preimage), asked), preimage.toHexKey())
        assertEquals(setOf(PaymentProblem.AMOUNT_NOT_PROVEN), receipt(1_000_000, proof).proofProblems(proof, 1_000_000))
    }

    @Test
    fun whatWasNotCheckedDoesNotPass() {
        fun check(
            medium: String,
            request: String,
        ) = PaymentOptionTag(medium, request).let { request(it).optionProblems(it, asked) }

        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), check("lightning", "garbage"))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), check("lightning", "?!@#$"))
        assertEquals(setOf(PaymentProblem.INVALID_INVOICE), check("Lightning", "lnbc1garbage"))
        assertEquals(setOf(PaymentProblem.INVALID_ADDRESS), check("bitcoin", "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"))
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), check("bitcoin", "bitcoin:$bitcoin?amount=0.00000101"))
        for ((medium, value) in listOf("lightning" to "lnurl1dp68gurn8ghj7", "lightning" to "lno1abc", "ecash" to "creqA", "fiat" to "IBAN", "lnurlcash" to "x", "pigeon" to "coop")) {
            assertEquals(setOf(PaymentProblem.NOT_CHECKABLE), check(medium, value), medium)
        }
        assertEquals(emptySet(), check("BITCOIN", bitcoin))
        assertEquals(emptySet(), check("bitcoin", "bitcoin:$bitcoin?amount=0.000001"))
        assertEquals(emptySet(), check("Lightning", "lightning:Shop@example.com"))
        assertEquals(PaymentMedium.LIGHTNING, PaymentOptionTag("Lightning", "x").medium)
        assertEquals("Lightning", PaymentOptionTag("Lightning", "x").mediumCode)
    }

    @Test
    fun aRequestWithoutAnAmountIsNotPayable() {
        val option = PaymentOptionTag("lightning", "a@b.com")
        assertEquals(setOf(PaymentProblem.NO_AMOUNT), request(option, amount = false).optionProblems(option, asked))
        assertEquals(setOf(PaymentProblem.NO_AMOUNT), request(option, arrayOf("amount", "1")).optionProblems(option, asked), "two amounts")
    }

    @Test
    fun anUnreadableExpirationStopsThePayment() {
        val option = PaymentOptionTag("lightning", "a@b.com")
        assertEquals(setOf(PaymentProblem.INVALID_EXPIRATION), request(option, arrayOf("expiration", "soon")).optionProblems(option, asked))
        assertEquals(setOf(PaymentProblem.INVALID_EXPIRATION), request(option, arrayOf("expiration", "9999999999"), arrayOf("expiration", "1")).optionProblems(option, asked))
    }

    @Test
    fun aPaymentIsRecognizedHoweverItIsWritten() {
        assertEquals(PaymentProofTag("Lightning", "", "ab").identity(), PaymentProofTag("lightning", "", "ab").identity())
        assertNotEquals(PaymentProofTag("bitcoin", "a1", "ab").identity(), PaymentProofTag("bitcoin", "a2", "ab").identity())
        for (same in listOf(bitcoin.uppercase(), " $bitcoin", "bitcoin:$bitcoin?amount=1&label=x")) {
            assertEquals(PaymentProofTag("bitcoin", bitcoin, "ab").identity(), PaymentProofTag("Bitcoin", same, "AB").identity(), same)
        }
    }

    @Test
    fun anEndlessInvoiceDoesNotWrapAround() {
        // `x` of 13 groups of 5 bits, all ones: past 63 bits.
        val invoice = LnInvoiceUtil.parseInvoice(TestInvoices.of("lnbc", sha256(preimage), asked, expiryGroups = List(13) { 31 }))!!
        assertEquals(Long.MAX_VALUE, invoice.expiresAt())
    }

    @Test
    fun aSealDoesNotEndARequest() =
        runTest {
            val rumor = RumorAssembler.assembleRumor(merchant, PaymentRequestEvent.build(PTag(buyer.pubKey), "o", 5, listOf(PaymentOptionTag("bitcoin", "x"))))
            val read = SealEvent.create(Rumor.create(rumor), buyer.pubKey, merchant, expirationDelta = 5).unsealThrowing(buyer)
            assertNull((read as PaymentRequestEvent).requestExpiration())
        }

    @Test
    fun aSealOfSomebodyElsesOrderIsRefused() =
        runTest {
            val rumor: Event = receipt(5, PaymentProofTag("fiat", "a", "b"))
            val seal = SealEvent.create(Rumor.create(rumor), buyer.pubKey, merchant)
            assertFailsWith<IllegalArgumentException> { seal.unsealThrowing(buyer) }
            assertNull(seal.unsealOrNull(buyer))
            val anonymous = Rumor(null, null, rumor.createdAt, rumor.kind, rumor.tags, rumor.content)
            assertFailsWith<IllegalArgumentException> { SealEvent.create(anonymous, buyer.pubKey, merchant).unsealThrowing(buyer) }
        }

    @Test
    fun aReceiptIsCheckedAgainstWhatWasAsked() {
        // The buyer pays 1 sat, and says so: the merchant asked for 100.
        val proof = PaymentProofTag(PaymentMedium.LIGHTNING, TestInvoices.of("lnbc10n", sha256(preimage), asked), preimage.toHexKey())
        assertEquals(emptySet(), receipt(1, proof).proofProblems(proof, 1))
        assertEquals(setOf(PaymentProblem.RECEIPT_AMOUNT_DIFFERS, PaymentProblem.AMOUNT_DIFFERS), receipt(1, proof).proofProblems(proof, 100))
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), receipt(100, proof).proofProblems(proof, 100))
        val token = PaymentProofTag(PaymentMedium.ECASH, "m", "cashuA")
        assertEquals(setOf(PaymentProblem.RECEIPT_AMOUNT_DIFFERS, PaymentProblem.NOT_CHECKABLE), receipt(1, token).proofProblems(token, 100))
    }

    @Test
    fun anAmountDoesNotWrapAroundIntoTheInvoices() {
        val invoice = TestInvoices.of("lnbc10n", sha256(preimage), asked)
        // 1000 times this is 1000 again, in 64 bits.
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), checkInvoice(invoice, 1L + (1L shl 61), asked))
    }

    @Test
    fun aMessageThatNamesTwoOrdersSaysSo() {
        val template = OrderStatusEvent.build(PTag(merchant.pubKey), "o", OrderStatus.CANCELLED)
        val message = RumorAssembler.assembleRumor(buyer, template)
        val bought = OrderKey(buyer.pubKey, merchant.pubKey, "o")
        assertEquals(listOf(bought), message.orderKeysIn { it == bought })
        assertEquals(setOf(bought, bought.swapped()), message.orderKeysIn { true }.toSet())
        assertEquals(emptyList(), message.orderKeysIn { false })
    }

    @Test
    fun aLowerCaseCurrencyIsReportedAndSold() {
        val listing = ClassifiedsEvent("11".repeat(32), merchant.pubKey, 1L, arrayOf(arrayOf("d", "a"), arrayOf("title", "a"), arrayOf("price", "5", "usd")), "", "")
        assertTrue(listing.isPurchasable())
        assertEquals(1, listing.problems().size)
    }

    @Test
    fun onlyRealKeysNameSomebody() {
        val key = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"
        assertNull(ReviewSubject.parse("p:" + key.uppercase()))
        assertNull(ReviewSubject.parse("p:${key}00"))
        assertNull(ReviewSubject.parse("a:30402:${key.uppercase()}:x"))
        assertNull(OrderKey.parse("${key}00:$key:x"))
    }

    @Test
    fun aHandlerLinkRunsNothing() {
        val opened =
            listOf("javascript:x('<bech32>')", "data:text/html,<bech32>", "file:///<bech32>", "intent://<bech32>#Intent;end", "content://<bech32>", " JavaScript:<bech32>", "java\nscript:<bech32>")
                .filter { uri -> AppDefinitionEvent("11".repeat(32), merchant.pubKey, 1L, arrayOf(arrayOf("android", uri)), "", "").linkTo(Address(30402, merchant.pubKey, "x"), PlatformType.ANDROID) != null }
        assertEquals(emptyList(), opened)
        assertIs<String>(AppDefinitionEvent("11".repeat(32), merchant.pubKey, 1L, arrayOf(arrayOf("android", "shop:<bech32>")), "", "").linkTo(Address(30402, merchant.pubKey, "x"), PlatformType.ANDROID))
    }
}
