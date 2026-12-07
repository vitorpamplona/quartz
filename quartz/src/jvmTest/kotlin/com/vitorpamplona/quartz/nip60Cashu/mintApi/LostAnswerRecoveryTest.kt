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
package com.vitorpamplona.quartz.nip60Cashu.mintApi

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip60Cashu.bdhke.Bdhke
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PK
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.schnorr256k1.kotlin.Schnorr256k1
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.SecureRandom

/**
 * A signing request whose answer is lost after the mint did the work: the connection drops,
 * or the HTTP client resends the request and a mint without NUT-19 caching refuses the resend
 * ("proofs already spent"). Found by Amethyst's cashu-mints interop harness against Nutshell
 * 0.21, where the swap's outputs were left only at the mint, and a nutzap's recipient-locked
 * ones, whose secrets are random, were lost for good.
 *
 * [CashuMintOperations] asks the mint (NUT-09) for the signatures of its own blinded messages
 * and takes them only when the mint confirms the request ran.
 */
class LostAnswerRecoveryTest {
    private val keysetId = "00ad268c4d1f5826"

    private enum class Loss { NONE, DROP, RESEND_REFUSED }

    /** A fee-free mint that really signs, with one key for every amount. */
    private class FakeMint(
        private val keysetId: String,
    ) : MintHttpTransport {
        private val json = Json { ignoreUnknownKeys = true }
        val privKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        private val pubKeyHex = Schnorr256k1.pubkeyCompress(Schnorr256k1.pubkeyCreate(privKey)!!)!!.toHexKey()
        private val signed = HashMap<String, BlindSignatureDto>()
        private val spentYs = HashSet<String>()
        private var quoteIssued = false

        /** How the next swap or mint loses its answer. */
        var loss = Loss.NONE

        /** Refuse swaps as "outputs already signed" without running them, and answer every restore: another install. */
        var anotherInstall = false
        var restores = 0

        private fun y(secret: String) = Bdhke.hashToCurveCompressed(secret.encodeToByteArray()).toHexKey()

        private fun sign(out: BlindedMessageDto) = BlindSignatureDto(amount = out.amount, id = out.id, cTick = Bdhke.sign(out.bTick.hexToByteArray(), privKey).toHexKey())

        private fun ok(signatures: List<BlindSignatureDto>) = MintHttpResponse(200, json.encodeToString(SwapResponseDto(signatures)))

        private fun refuse(
            code: Int,
            detail: String,
        ) = MintHttpResponse(400, """{"code":$code,"detail":"$detail"}""")

        /** Runs the request, then answers it the way [loss] says. */
        private fun answer(signatures: List<BlindSignatureDto>): MintHttpResponse {
            val how = loss
            loss = Loss.NONE
            return when (how) {
                Loss.NONE -> ok(signatures)
                Loss.DROP -> throw IOException("unexpected end of stream")
                Loss.RESEND_REFUSED -> refuse(11001, "proofs already spent")
            }
        }

        override suspend fun get(url: String): MintHttpResponse {
            val keys = (0..20).joinToString(",") { "\"${1L shl it}\":\"$pubKeyHex\"" }
            return when {
                url.endsWith("/v1/keysets") -> {
                    MintHttpResponse(200, """{"keysets":[{"id":"$keysetId","unit":"sat","active":true,"input_fee_ppk":0}]}""")
                }

                url.endsWith("/v1/keys") -> {
                    MintHttpResponse(200, """{"keysets":[{"id":"$keysetId","unit":"sat","keys":{$keys}}]}""")
                }

                url.contains("/v1/mint/quote/bolt11/") -> {
                    MintHttpResponse(200, """{"quote":"q1","request":"lnbc1","state":"${if (quoteIssued) "ISSUED" else "PAID"}"}""")
                }

                else -> {
                    MintHttpResponse(404, "{}")
                }
            }
        }

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse =
            when {
                url.endsWith("/v1/swap") -> swap(json)
                url.endsWith("/v1/mint/bolt11") -> mint(json)
                url.endsWith("/v1/restore") -> restore(json)
                url.endsWith("/v1/checkstate") -> checkState(json)
                else -> MintHttpResponse(404, "{}")
            }

        private fun swap(body: String): MintHttpResponse {
            val request = json.decodeFromString<SwapRequestDto>(body)
            if (anotherInstall) return refuse(11003, "outputs already signed")
            if (request.inputs.any { y(it.secret) in spentYs }) return refuse(11001, "proofs already spent")
            request.inputs.forEach { spentYs += y(it.secret) }
            val signatures = request.outputs.map { out -> sign(out).also { signed[out.bTick] = it } }
            return answer(signatures)
        }

        private fun mint(body: String): MintHttpResponse {
            val request = json.decodeFromString<MintBolt11RequestDto>(body)
            if (quoteIssued) return refuse(20002, "quote already issued")
            quoteIssued = true
            val signatures = request.outputs.map { out -> sign(out).also { signed[out.bTick] = it } }
            return answer(signatures)
        }

        private fun restore(body: String): MintHttpResponse {
            restores++
            val request = json.decodeFromString<RestoreRequestDto>(body)
            val known = request.outputs.filter { anotherInstall || it.bTick in signed }
            return MintHttpResponse(200, json.encodeToString(RestoreResponseDto(outputs = known, signatures = known.map { signed[it.bTick] ?: sign(it) })))
        }

        private fun checkState(body: String): MintHttpResponse {
            val request = json.decodeFromString<CheckStateRequestDto>(body)
            val states = request.ys.joinToString(",") { y -> """{"Y":"$y","state":"${if (y in spentYs) "SPENT" else "UNSPENT"}"}""" }
            return MintHttpResponse(200, """{"states":[$states]}""")
        }
    }

    private fun ops(mint: FakeMint) = CashuMintOperations(MintHttpClient("https://mint.example.com", transport = mint))

    private fun inputs(vararg amounts: Long) =
        amounts.map { amount ->
            val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHexKey()
            CashuProof(id = keysetId, amount = amount, secret = secret, c = Schnorr256k1.pubkeyCompress(Schnorr256k1.pubkeyCreate(ByteArray(32).also { SecureRandom().nextBytes(it) })!!)!!.toHexKey())
        }

    /** Each proof unblinds to a valid signature of the mint's key: the recovery handed back spendable ecash. */
    private fun assertSpendable(
        mint: FakeMint,
        proofs: List<CashuProof>,
    ) = proofs.forEach { assertTrue("proof ${it.amount} does not verify", Bdhke.verify(it.secret.encodeToByteArray(), it.c.hexToByteArray(), mint.privKey)) }

    @Test
    fun `a swap whose answer is lost returns the proofs the mint signed`() =
        runBlocking {
            val mint = FakeMint(keysetId).apply { loss = Loss.DROP }

            val result = ops(mint).swap(inputs(64), targetSplit = 10)

            assertEquals(10L, result.send.sumOf { it.amount })
            assertEquals(54L, result.keep.sumOf { it.amount })
            assertSpendable(mint, result.send + result.keep)
        }

    @Test
    fun `a resend refused as already spent is the swap the mint ran`() =
        runBlocking {
            val mint = FakeMint(keysetId).apply { loss = Loss.RESEND_REFUSED }

            val result = ops(mint).swap(inputs(32, 16), targetSplit = 21)

            assertEquals(21L, result.send.sumOf { it.amount })
            assertEquals(27L, result.keep.sumOf { it.amount })
            assertSpendable(mint, result.send + result.keep)
        }

    @Test
    fun `a nutzap swap whose answer is lost returns the recipient-locked proofs`() =
        runBlocking {
            val mint = FakeMint(keysetId).apply { loss = Loss.DROP }
            val recipient = Schnorr256k1.pubkeyCompress(Schnorr256k1.pubkeyCreate(ByteArray(32).also { SecureRandom().nextBytes(it) })!!)!!.toHexKey()

            val result = ops(mint).swapToLocked(inputs(64), recipientP2pkPubkeyHex = recipient, targetSplit = 10)

            assertEquals(10L, result.send.sumOf { it.amount })
            result.send.forEach { assertNotNull("send proof is P2PK-locked", P2PK.parseSecret(it.secret)) }
            assertSpendable(mint, result.send + result.keep)
        }

    @Test
    fun `a mint request whose answer is lost returns the proofs issued for the quote`() =
        runBlocking {
            val mint = FakeMint(keysetId).apply { loss = Loss.DROP }

            val minted = ops(mint).mintProofs(quote = "q1", amountSats = 21)

            assertEquals(21L, minted.proofs.sumOf { it.amount })
            assertSpendable(mint, minted.proofs)
        }

    /** Another install of the seed derives the same blinded messages: its signatures are not this request's. */
    @Test
    fun `signatures for outputs another install signed are not taken while the inputs are unspent`() {
        val mint = FakeMint(keysetId).apply { anotherInstall = true }

        val error = assertThrows(MintHttpException::class.java) { runBlocking { ops(mint).swap(inputs(64), targetSplit = 10) } }

        assertEquals(11003, error.code)
        assertEquals("the mint was asked whether it signed them", 1, mint.restores)
    }

    @Test
    fun `a refusal of the request itself asks the mint nothing more`() {
        val mint = FakeMint(keysetId)
        val spent = inputs(64)
        runBlocking { ops(mint).swap(spent, targetSplit = 10) }

        // Spending the same inputs again in a new request: a plain double spend, not a lost answer.
        val error = assertThrows(MintHttpException::class.java) { runBlocking { ops(mint).swap(spent, targetSplit = 10) } }

        assertEquals(11001, error.code)
        assertEquals("the restore found nothing of this request's", 1, mint.restores)
    }
}
