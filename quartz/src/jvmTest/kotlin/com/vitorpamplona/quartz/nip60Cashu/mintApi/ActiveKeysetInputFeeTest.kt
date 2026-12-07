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

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CashuMintOperations.activeKeysetInputFeeFor] at a mint whose `/v1/keys` omits `input_fee_ppk`
 * (NUT-01 makes it optional there; Nutshell before 0.19 leaves it out) while `/v1/keysets` has it.
 * The melt swaps its inputs down to this estimate, and [CashuMintOperations.meltProofs] prices them
 * from `/v1/keysets`: an estimate of 0 left every swapped-down melt a sat short.
 */
class ActiveKeysetInputFeeTest {
    private val keyset = "00c7d1f74bf4c73e"

    private class FakeMint(
        private val keysetId: String,
        private val keysFeePpk: Long?,
        private val keysetsFeePpk: Long,
    ) : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse =
            when {
                url.endsWith("/v1/keysets") -> {
                    MintHttpResponse(200, """{"keysets":[{"id":"$keysetId","unit":"sat","active":true,"input_fee_ppk":$keysetsFeePpk}]}""")
                }

                url.endsWith("/v1/keys") -> {
                    MintHttpResponse(200, """{"keysets":[{"id":"$keysetId","unit":"sat","input_fee_ppk":${keysFeePpk ?: "null"},"keys":{}}]}""")
                }

                else -> {
                    MintHttpResponse(404, "{}")
                }
            }

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = MintHttpResponse(404, "{}")
    }

    private fun ops(mint: FakeMint) = CashuMintOperations(MintHttpClient("https://mint.example.com", transport = mint))

    @Test
    fun `a fee missing from the keys response comes from the keysets list`() {
        // 22 sats = 16 + 4 + 2: three inputs at 100 ppk, a 1-sat fee.
        val fee = runBlocking { ops(FakeMint(keyset, keysFeePpk = null, keysetsFeePpk = 100)).activeKeysetInputFeeFor(22) }
        assertEquals(1L, fee)
    }

    @Test
    fun `a fee in the keys response is used as it is`() {
        val fee = runBlocking { ops(FakeMint(keyset, keysFeePpk = 1000, keysetsFeePpk = 100)).activeKeysetInputFeeFor(22) }
        assertEquals(3L, fee)
    }
}
