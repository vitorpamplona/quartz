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
package com.vitorpamplona.quartz.nip57Zaps

import com.vitorpamplona.quartz.utils.toLongValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** A receipt's derived values are computed once and kept, a null answer included. */
class ZapReceiptCachesTest {
    private val sender = "99bb5591c9116600f845107d31f9b59e2f7c7e09a1ff802e84f1d43da557ca64"
    private val recipient = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val sig = "00".repeat(64)

    // BOLT-11's 2500u example: 250,000 sats.
    private val invoice =
        "lnbc2500u1pvjluezsp5zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zygspp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdq5xysxxatsyp3k7enxv4jsxqzpu9qrsgquk0rl77nj30yxdy8j9vdx85fkpmdla2087ne0xh8nhedh8w27kyke0lp53ut353s06fv3qfegext0eh0ymjpf39tuven09sam30g4vgpfna3rh"

    private fun receipt(vararg extra: Array<String>): ZapReceiptEvent {
        val request = ZapRequestEvent("33".repeat(32), sender, 1700000000, arrayOf(arrayOf("p", recipient)), "", sig)
        return ZapReceiptEvent(
            "55".repeat(32),
            "66".repeat(32),
            1700000001,
            arrayOf(arrayOf("p", recipient), arrayOf("description", request.toJson()), *extra),
            "",
            sig,
        )
    }

    @Test
    fun amountIsParsedOnce() {
        val event = receipt(arrayOf("bolt11", invoice))
        val amount = assertNotNull(event.amount)
        assertEquals(250000L, amount.toLongValue())
        assertSame(amount, event.amount)
    }

    @Test
    fun aMissingAmountStaysNull() {
        val event = receipt()
        assertNull(event.amount)
        assertNull(event.amount)

        val unparseable = receipt(arrayOf("bolt11", "lnbc-not-an-invoice"))
        assertNull(unparseable.amount)
        assertNull(unparseable.amount)
    }

    @Test
    fun theZapRequestIsOneInstance() {
        val event = receipt()
        val request = assertNotNull(event.zapRequest)
        assertEquals(sender, request.pubKey)
        assertSame(request, event.zapRequest)
    }
}
