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
package com.vitorpamplona.quartz.nip47WalletConnect

import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.CancelHoldInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetInfoSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaySuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ReceiveSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.SettleHoldInvoiceSuccessResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ResponseTest {
    // --- PayInvoice Success ---

    @Test
    fun testPayInvoiceSuccessDeserialization() {
        val json = """{"result_type":"pay_invoice","result":{"preimage":"0123456789abcdef"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PayInvoiceSuccessResponse>(response)
        assertEquals("0123456789abcdef", response.result?.preimage)
    }

    @Test
    fun testPayInvoiceSuccessGuessWithoutResultType() {
        val json = """{"result":{"preimage":"0123456789abcdef"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PayInvoiceSuccessResponse>(response)
        assertEquals("0123456789abcdef", response.result?.preimage)
    }

    // --- Pay Success (nwc#2 BOLT12) ---

    @Test
    fun testPaySuccessWithPayerProofDeserialization() {
        val json =
            """{"result_type":"pay","result":{"state":"settled","instruction_type":"bolt12","amount":21000,"fees_paid":100,"payment_hash":"abc","preimage":"def","payer_proof":"lnp1xyz","settled_at":1693876497}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PaySuccessResponse>(response)
        assertEquals("settled", response.result?.state)
        assertEquals("bolt12", response.result?.instruction_type)
        assertEquals(21_000L, response.result?.amount)
        assertEquals(100L, response.result?.fees_paid)
        assertEquals("abc", response.result?.payment_hash)
        assertEquals("def", response.result?.preimage)
        assertEquals("lnp1xyz", response.result?.payer_proof)
        assertEquals(1693876497L, response.result?.settled_at)
    }

    @Test
    fun testPaySuccessWithoutPayerProof() {
        // payer_proof is best-effort ("optional if unavailable") — absence must parse fine.
        val json = """{"result_type":"pay","result":{"state":"settled","preimage":"def"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PaySuccessResponse>(response)
        assertEquals("def", response.result?.preimage)
        assertNull(response.result?.payer_proof)
    }

    @Test
    fun testPayErrorUnsupportedInstruction() {
        val json = """{"result_type":"pay","error":{"code":"UNSUPPORTED_PAYMENT_INSTRUCTION","message":"no bolt12"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<NwcErrorResponse>(response)
        assertEquals(NwcErrorCode.UNSUPPORTED_PAYMENT_INSTRUCTION, response.error?.code)
    }

    // --- Receive Success (nwc#2) ---

    @Test
    fun testReceiveSuccessDeserialization() {
        val json = """{"result_type":"receive","result":{"bip321":"bitcoin:?lightning=lnbc1&lno=lno1","transaction_id":"tx1"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<ReceiveSuccessResponse>(response)
        assertEquals("bitcoin:?lightning=lnbc1&lno=lno1", response.result?.bip321)
        assertEquals("tx1", response.result?.transaction_id)
    }

    // --- PayKeysend Success ---

    @Test
    fun testPayKeysendSuccessDeserialization() {
        val json = """{"result_type":"pay_keysend","result":{"preimage":"abc123","fees_paid":50}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PayKeysendSuccessResponse>(response)
        assertEquals("abc123", response.result?.preimage)
        assertEquals(50L, response.result?.fees_paid)
    }

    // --- ListTransactions Success ---

    @Test
    fun testListTransactionsEmptyResult() {
        val json = """{"result_type":"list_transactions","result":{"transactions":[]}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<ListTransactionsSuccessResponse>(response)
        assertNotNull(response.result?.transactions)
        assertEquals(0, response.result.transactions.size)
    }

    // --- CancelHoldInvoice Success ---

    @Test
    fun testCancelHoldInvoiceSuccessDeserialization() {
        val json = """{"result_type":"cancel_hold_invoice","result":{}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<CancelHoldInvoiceSuccessResponse>(response)
    }

    // --- SettleHoldInvoice Success ---

    @Test
    fun testSettleHoldInvoiceSuccessDeserialization() {
        val json = """{"result_type":"settle_hold_invoice","result":{}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<SettleHoldInvoiceSuccessResponse>(response)
    }

    // --- Generic Error Response ---

    @Test
    fun testGenericErrorForGetBalance() {
        val json = """{"result_type":"get_balance","error":{"code":"UNAUTHORIZED","message":"No wallet connected"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<NwcErrorResponse>(response)
        assertEquals("get_balance", response.resultType)
        assertEquals(NwcErrorCode.UNAUTHORIZED, response.error?.code)
        assertEquals("No wallet connected", response.error?.message)
    }

    // --- GetInfo with extended fields ---

    @Test
    fun testGetInfoExtensionsRoundTrip() {
        val json =
            """{"result_type":"get_info","result":{"methods":["pay_invoice","get_info","list_transactions"],"extensions":["02","05"],"notifications":["payment_received"]}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<GetInfoSuccessResponse>(response)
        assertEquals(listOf("02", "05"), response.result?.extensions)
        assertEquals(listOf("payment_received"), response.result?.notifications)

        val reparsed = OptimizedJsonMapper.fromJsonTo<Response>(OptimizedJsonMapper.toJson(response))
        assertIs<GetInfoSuccessResponse>(reparsed)
        assertEquals(listOf("02", "05"), reparsed.result?.extensions)
    }

    @Test
    fun testGetInfoWithoutExtensions() {
        val json = """{"result_type":"get_info","result":{"methods":["pay_invoice"]}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<GetInfoSuccessResponse>(response)
        assertNull(response.result?.extensions)
    }

    // --- Every refusal must be renderable (IErrorResponseLike) ---
    //
    // Field report, BrollyZapper 2026-08-25: a QUOTA_EXCEEDED on pay_invoice and a
    // RESTRICTED on list_transactions both reached the phone and showed nothing.
    // These pin the two payloads to a branch the UI can render.

    @Test
    fun testQuotaExceededPayInvoiceIsRenderable() {
        val json =
            """{"result_type":"pay_invoice","error":{"code":"QUOTA_EXCEEDED",""" +
                """"message":"this payment would exceed the connection's budget for this period"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<PayInvoiceErrorResponse>(response)
        assertIs<IErrorResponseLike>(response)
        assertEquals(NwcErrorCode.QUOTA_EXCEEDED, response.error?.code)
        assertEquals(
            "this payment would exceed the connection's budget for this period",
            (response as IErrorResponseLike).errorMessage(),
        )
    }

    @Test
    fun testRestrictedListTransactionsIsRenderable() {
        val json = """{"result_type":"list_transactions","error":{"code":"RESTRICTED","message":"sending is disabled on this node"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        // Not a pay_invoice, so the deserializer yields the generic shape. It must
        // still be renderable, or the transactions screen shows "no transactions yet".
        assertIs<NwcErrorResponse>(response)
        assertIs<IErrorResponseLike>(response)
        assertEquals("sending is disabled on this node", (response as IErrorResponseLike).errorMessage())
    }

    @Test
    fun testErrorWithoutResultTypeIsRenderable() {
        // NIP-47 does not require a wallet to echo result_type on an error.
        val json = """{"error":{"code":"RESTRICTED","message":"sending is disabled on this node"}}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        assertIs<NwcErrorResponse>(response)
        assertEquals("sending is disabled on this node", (response as IErrorResponseLike).errorMessage())
    }

    @Test
    fun testErrorMessageFallsBackToCodeNameWhenMessageMissing() {
        // `message` is optional in NIP-47; `code` alone must still produce text.
        val payInvoice = OptimizedJsonMapper.fromJsonTo<Response>("""{"result_type":"pay_invoice","error":{"code":"QUOTA_EXCEEDED"}}""")
        assertEquals("QUOTA_EXCEEDED", (payInvoice as IErrorResponseLike).errorMessage())

        val generic = OptimizedJsonMapper.fromJsonTo<Response>("""{"result_type":"list_transactions","error":{"code":"RESTRICTED"}}""")
        assertEquals("RESTRICTED", (generic as IErrorResponseLike).errorMessage())
    }

    // --- Null/missing result ---

    @Test
    fun testResponseWithNoResultOrError() {
        val json = """{"result_type":"pay_invoice"}"""
        val response = OptimizedJsonMapper.fromJsonTo<Response>(json)
        // Should still deserialize since result_type is present
        assertIs<PayInvoiceSuccessResponse>(response)
        assertNull(response.result)
    }
}
