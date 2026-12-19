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
package com.vitorpamplona.quartz.buzz.workflow

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuzzApprovalTokenTest {
    @Test
    fun grantCarriesTheTokenHashNotTheToken() {
        val token = "00000000-0000-0000-0000-000000000000"
        // sha256("00000000-0000-0000-0000-000000000000"), as buzz-cli `workflows approve --token` sends it.
        val hash = "12b9377cbe7e5c94e8a70d9d23929523d14afa954793130f8a3959c7b849aca8"
        assertEquals(hash, BuzzApprovalToken.hash(token))
        assertEquals(hash, ApprovalGrantEvent.build(BuzzApprovalToken.hash(token)).tags.first { it[0] == "d" }[1])
        assertTrue(BuzzApprovalToken.isToken(token))
        assertFalse(BuzzApprovalToken.isToken("a".repeat(64)))
    }
}
