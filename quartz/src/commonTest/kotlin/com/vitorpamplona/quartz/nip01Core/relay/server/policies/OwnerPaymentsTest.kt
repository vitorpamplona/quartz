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
package com.vitorpamplona.quartz.nip01Core.relay.server.policies

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip60Cashu.bdhke.Bdhke
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.intent.Bolt12ZapIntentEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ProofFixture
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidator
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.schnorr256k1.kotlin.Schnorr256k1
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class OwnerPaymentsTest {
    // The zap receipt fixtures of ZapReceiptValidatorTest: a 100,000 sat invoice and its request.
    private val invoice100kSats =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"
    private val provider = "be1d89794bf92de5dd64c1e60f6a2c70c140abac15c14fda99e75b6db4eaab86"
    private val owner = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val stranger = NostrSignerInternal(KeyPair())

    private fun receipt(
        signer: HexKey = provider,
        amountMillisats: Long = 100_000_000L,
    ): ZapReceiptEvent {
        val request =
            """{"id":"${"d".repeat(64)}","pubkey":"${stranger.pubKey}","created_at":1700000000,"kind":9734,""" +
                """"tags":[["p","$owner"],["amount","$amountMillisats"]],"content":"","sig":"${"e".repeat(128)}"}"""
        val tags = arrayOf(arrayOf("p", owner), arrayOf("bolt11", invoice100kSats), arrayOf("description", request))
        return ZapReceiptEvent("f".repeat(64), signer, 1700000001, tags, "", "0".repeat(128))
    }

    @Test
    fun aZapReceiptCountsWhenTheOwnersLightningServiceSignedIt() {
        val payments = OwnerPayments(owner)
        assertEquals(PaymentVerdict.Unproven, payments.check(receipt()), "no provider known yet")
        payments.settings = OwnerPaymentSettings(zapProviders = setOf(provider))
        assertEquals(PaymentVerdict.Paid, payments.check(receipt()))
        assertEquals(PaymentVerdict.Unproven, payments.check(receipt(signer = "a".repeat(64))), "someone else's service")
        assertEquals(PaymentVerdict.Unproven, payments.check(receipt(amountMillisats = 1_000)), "the invoice paid less than asked")
    }

    @Test
    fun aBolt12ZapCountsOncePerPaymentToTheOwnersOffer() =
        runTest {
            val nodeKey = KeyPair()
            val amount = 21_000L
            val offer = Bolt12ProofFixture.buildOffer(nodeKey, amount)
            val intent = stranger.sign(Bolt12ZapIntentEvent.buildProfileZap(owner, amount, offer, "ab".repeat(16), comment = "hi"))
            val proof = Bolt12ProofFixture.buildProof(nodeKey, KeyPair(), ByteArray(32) { 7 }, amount, Bolt12ZapValidator.NIP_URI_PREFIX + intent.id)
            val zap = stranger.sign(Bolt12ZapEvent.build(intent, proof, payerPubKey = stranger.pubKey))
            val again = stranger.sign(Bolt12ZapEvent.build(intent, proof, payerPubKey = stranger.pubKey, createdAt = zap.createdAt + 1))

            val payments = OwnerPayments(owner)
            assertEquals(PaymentVerdict.Unproven, payments.check(zap), "not one of the owner's offers")
            payments.settings = OwnerPaymentSettings(bolt12Offers = setOf(offer))
            assertEquals(PaymentVerdict.Paid, payments.check(zap))
            assertEquals(PaymentVerdict.Duplicate, payments.check(again), "the same payment in another event")
        }

    private val mint = "https://mint.example.com"
    private val keysetId = "00ad268c4d1f5826"
    private val mintKey = Bdhke.randomScalar()
    private val mintPub = Schnorr256k1.pubkeyCompress(Schnorr256k1.pubkeyCreate(mintKey)!!)!!.toHexKey()
    private val nutzapKey = KeyPair().pubKey.toHexKey()

    /** A 2-sat proof the mint signed, P2PK-locked to [lockedTo], with a NUT-12 Carol DLEQ. */
    private fun proof(lockedTo: HexKey = nutzapKey): String {
        val secret = """["P2PK",{"nonce":"${Bdhke.randomScalar().toHexKey()}","data":"02$lockedTo"}]"""
        val r = Bdhke.randomScalar()
        val (cPrime, e, s) = Bdhke.signFull(Bdhke.blind(secret.encodeToByteArray(), r), mintKey)
        val c = Bdhke.unblind(cPrime, r, mintPub.hexToByteArray())
        val escaped = secret.replace("\"", "\\\"")
        return """{"id":"$keysetId","amount":2,"secret":"$escaped","C":"${c.toHexKey()}","dleq":{"e":"${e.toHexKey()}","s":"${s.toHexKey()}","r":"${r.toHexKey()}"}}"""
    }

    private suspend fun nutzap(
        proofs: List<String>,
        mintUrl: String = mint,
    ) = stranger.sign(NutzapEvent.buildToUser("thanks", proofs, mintUrl, "sat", owner))

    @Test
    fun aNutzapCountsWhenEveryProofIsLockedToTheOwnerAndSignedByTheirMint() =
        runTest {
            val payments = OwnerPayments(owner)
            payments.settings = OwnerPaymentSettings(nutzapKey = nutzapKey, nutzapMints = mapOf("$mint/" to mapOf(keysetId to mapOf("2" to mintPub))))
            val good = listOf(proof(), proof())

            assertEquals(PaymentVerdict.Paid, payments.check(nutzap(good)))
            assertEquals(PaymentVerdict.Duplicate, payments.check(nutzap(good)), "the same proofs again")
            assertEquals(PaymentVerdict.Unproven, payments.check(nutzap(listOf(proof(lockedTo = KeyPair().pubKey.toHexKey())))), "locked to someone else")
            assertEquals(PaymentVerdict.Unproven, payments.check(nutzap(listOf(proof()), mintUrl = "https://other.example.com")), "not one of the owner's mints")
            val forged = proof().replace(Regex("\"e\":\"[0-9a-f]{64}\""), "\"e\":\"${Bdhke.randomScalar().toHexKey()}\"")
            assertEquals(PaymentVerdict.Unproven, payments.check(nutzap(listOf(forged))), "a DLEQ the mint didn't sign")
        }

    @Test
    fun anOnchainZapWaitsForItsLookupAndCountsOncePerTransaction() =
        runTest {
            val txid = "c".repeat(64)
            val payments = OwnerPayments(owner)
            val zap = stranger.sign(OnchainZapEvent.buildProfileZap(txid, owner, 1_000))
            assertEquals(PaymentVerdict.Pending, payments.check(zap))
            assertEquals(PaymentVerdict.Duplicate, payments.check(stranger.sign(OnchainZapEvent.buildProfileZap(txid, owner, 1_000, createdAt = zap.createdAt + 1))))

            // After a restart, what the relay stored is counted again.
            val restarted = OwnerPayments(owner)
            restarted.remember(zap)
            assertEquals(PaymentVerdict.Duplicate, restarted.check(zap))
        }

    @Test
    fun theInboxTakesPaymentsFromStrangersAndHoldsOnchainOnes() =
        runTest {
            val payments = OwnerPayments(owner).apply { settings = OwnerPaymentSettings(zapProviders = setOf(provider)) }
            val held = mutableListOf<String>()
            val policy = OwnerInboxPolicy(owner, isTrusted = { false }, payments = payments, onPending = { held += it.id })

            assertIs<PolicyResult.Accepted<EventCmd>>(policy.accept(EventCmd(receipt())))
            val note = stranger.sign(TextNoteEvent.build("hi") { add(arrayOf("p", owner)) })
            assertIs<PolicyResult.Rejected<EventCmd>>(policy.accept(EventCmd(note)), "an unpaid note from a stranger")

            val zap = stranger.sign(OnchainZapEvent.buildProfileZap("c".repeat(64), owner, 1_000))
            val result = assertIs<PolicyResult.Rejected<EventCmd>>(policy.accept(EventCmd(zap)))
            assertEquals("restricted: held until its on-chain payment is verified", result.reason)
            assertEquals(listOf(zap.id), held)

            val trusting = OwnerInboxPolicy(owner, isTrusted = { true }, payments = OwnerPayments(owner), onPending = { held += it.id })
            assertIs<PolicyResult.Accepted<EventCmd>>(trusting.accept(EventCmd(zap)), "a friend's on-chain zap isn't held")
            assertEquals(1, held.size)
        }
}
