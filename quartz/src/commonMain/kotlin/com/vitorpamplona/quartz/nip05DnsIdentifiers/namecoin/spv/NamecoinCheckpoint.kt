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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.spv

/** The only trust anchor accepted by the experimental mainnet SPV verifier. */
data class NamecoinCheckpoint(
    val height: Int,
    val rawHeaderHex: String,
    val blockHash: String,
    val chainWork: String,
    val headerTreeRoot: String,
) {
    companion object {
        const val PRE_CHECKPOINT_HEADERS = 10
        const val MAX_POST_CHECKPOINT_HEADERS = 4032

        /** Height 856800 is exactly a 2016-block retarget boundary. */
        val MAINNET =
            NamecoinCheckpoint(
                height = 856_800,
                rawHeaderHex =
                    "04010100a0f5df644509797898048a8137f97f6281cae6691b0ffefa948c02792726b70b28" +
                        "c185313eda74fd7ced73ecb180ff08d6cf3bf157f4bc317ef6910f0e0fe1aa38892a6b1b97031700000000",
                blockHash = "6a53a3cdffb37185f0fd5fc418f31ac1ff33abc2c3630bbc074da60deec4922a",
                chainWork = "0000000000000000000000000000000000000000d54e2124264c962fcd4969e2",
                headerTreeRoot = "e9b7ad4ff7406e98fba92cac5b86f315545775f1f67084df18ea3f6f82fe3d7b",
            )

        val DEFAULT = MAINNET
    }
}
