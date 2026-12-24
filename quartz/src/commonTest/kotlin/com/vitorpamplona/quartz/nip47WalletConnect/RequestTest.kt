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
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.CancelHoldInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.CreateConnectionMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBudgetMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetInfoMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ReceiveMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.SignMessageMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RequestTest {
    // --- PayInvoice ---

    @Test
    fun testPayInvoiceSerialization() {
        val request = PayInvoiceMethod.create("lnbc50n1...")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"pay_invoice\""))
        assertTrue(json.contains("\"invoice\":\"lnbc50n1...\""))
    }

    @Test
    fun testPayInvoiceWithAmountDeserialization() {
        val json = """{"method":"pay_invoice","params":{"invoice":"lnbc50n1...","amount":1000}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<PayInvoiceMethod>(request)
        assertEquals("lnbc50n1...", request.params?.invoice)
        assertEquals(1000L, request.params?.amount)
    }

    // --- Pay (nwc#2 BOLT12/BIP321) ---

    @Test
    fun testPaySerialization() {
        val request = PayMethod.create("bitcoin:?lno=lno1abc", amount = 21_000L, payerNote = "nostr:nipB1:deadbeef")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"pay\""))
        assertTrue(json.contains("\"payment\":\"bitcoin:?lno=lno1abc\""))
        assertTrue(json.contains("\"amount\":21000"))
        assertTrue(json.contains("\"payer_note\":\"nostr:nipB1:deadbeef\""))
    }

    @Test
    fun testPayDeserialization() {
        val json = """{"method":"pay","params":{"payment":"bitcoin:?lno=lno1abc","amount":21000,"payer_note":"nostr:nipB1:deadbeef"}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<PayMethod>(request)
        assertEquals("bitcoin:?lno=lno1abc", request.params?.payment)
        assertEquals(21_000L, request.params?.amount)
        assertEquals("nostr:nipB1:deadbeef", request.params?.payer_note)
    }

    @Test
    fun testPayAmountlessDeserialization() {
        val json = """{"method":"pay","params":{"payment":"bitcoin:?lno=lno1abc"}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<PayMethod>(request)
        assertEquals("bitcoin:?lno=lno1abc", request.params?.payment)
        assertNull(request.params?.amount)
        assertNull(request.params?.payer_note)
    }

    // --- Receive (nwc#2) ---

    @Test
    fun testReceiveSerialization() {
        val request = ReceiveMethod.create(amount = 21_000L, description = "tip jar")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"receive\""))
        assertTrue(json.contains("\"amount\":21000"))
        assertTrue(json.contains("\"description\":\"tip jar\""))
    }

    @Test
    fun testReceiveDeserialization() {
        val json = """{"method":"receive","params":{"amount":21000,"description":"tip jar"}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<ReceiveMethod>(request)
        assertEquals(21_000L, request.params?.amount)
        assertEquals("tip jar", request.params?.description)
    }

    // --- PayKeysend ---

    @Test
    fun testPayKeysendSerialization() {
        val request = PayKeysendMethod.create(1000L, "pubkey123")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"pay_keysend\""))
        assertTrue(json.contains("\"amount\":1000"))
        assertTrue(json.contains("\"pubkey\":\"pubkey123\""))
    }

    // --- MakeInvoice ---

    @Test
    fun testMakeInvoiceSerialization() {
        val request = MakeInvoiceMethod.create(5000L, "test")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"make_invoice\""))
        assertTrue(json.contains("\"amount\":5000"))
    }

    // --- LookupInvoice ---

    @Test
    fun testLookupInvoiceDeserialization() {
        val json = """{"method":"lookup_invoice","params":{"payment_hash":"abc123"}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<LookupInvoiceMethod>(request)
        assertEquals("abc123", request.params?.payment_hash)
    }

    // --- ListTransactions ---

    @Test
    fun testListTransactionsDeserialization() {
        val json = """{"method":"list_transactions","params":{"from":1000,"until":2000,"limit":10}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<ListTransactionsMethod>(request)
        assertEquals(1000L, request.params?.from)
        assertEquals(2000L, request.params?.until)
        assertEquals(10, request.params?.limit)
        // Omitted is how an absent optional param arrives, and it must read as null
        // rather than as a default — this is the shape we now send.
        assertNull(request.params?.offset)
    }

    // --- GetBalance ---

    @Test
    fun testGetBalanceSerialization() {
        val request = GetBalanceMethod.create()
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"get_balance\""))
    }

    @Test
    fun testGetBalanceDeserialization() {
        val json = """{"method":"get_balance"}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<GetBalanceMethod>(request)
    }

    // --- GetInfo ---

    @Test
    fun testGetInfoDeserialization() {
        val json = """{"method":"get_info"}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<GetInfoMethod>(request)
    }

    // --- CancelHoldInvoice ---

    @Test
    fun testCancelHoldInvoiceDeserialization() {
        val json = """{"method":"cancel_hold_invoice","params":{"payment_hash":"abc123"}}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<CancelHoldInvoiceMethod>(request)
        assertEquals("abc123", request.params?.payment_hash)
    }

    // --- GetBudget ---

    @Test
    fun testGetBudgetSerialization() {
        val request = GetBudgetMethod.create()
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"get_budget\""))
    }

    @Test
    fun testGetBudgetDeserialization() {
        val json = """{"method":"get_budget"}"""
        val request = OptimizedJsonMapper.fromJsonTo<Request>(json)
        assertIs<GetBudgetMethod>(request)
    }

    // --- SignMessage ---

    @Test
    fun testSignMessageSerialization() {
        val request = SignMessageMethod.create("test message")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"sign_message\""))
        assertTrue(json.contains("\"message\":\"test message\""))
    }

    // --- CreateConnection ---

    @Test
    fun testCreateConnectionSerialization() {
        val request = CreateConnectionMethod.create(pubkey = "abc123", name = "My App")
        val json = OptimizedJsonMapper.toJson(request)
        assertTrue(json.contains("\"method\":\"create_connection\""))
        assertTrue(json.contains("\"pubkey\":\"abc123\""))
        assertTrue(json.contains("\"name\":\"My App\""))
    }

    // --- Unknown method ---

    @Test
    fun testUnknownMethodReturnsNull() {
        val json = """{"method":"unknown_method","params":{}}"""
        assertFailsWith<IllegalArgumentException> {
            OptimizedJsonMapper.fromJsonTo<Request>(json)
        }
    }
}
