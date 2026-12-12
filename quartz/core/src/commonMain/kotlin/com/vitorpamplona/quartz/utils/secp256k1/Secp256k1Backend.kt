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
package com.vitorpamplona.quartz.utils.secp256k1

import com.vitorpamplona.quartz.utils.InternalQuartzApi

/**
 * The secp256k1 operations Quartz runs with secret keys ([com.vitorpamplona.quartz.utils.Secp256k1Instance],
 * Cashu's blinding and NUT-20 signing), behind one seam so each platform picks the implementation:
 * libsecp256k1 (ACINQ's secp256k1-kmp, constant-time) wherever it builds, and the pure-Kotlin
 * [KotlinSecp256k1Backend] where it doesn't. secp256k1-kmp has no JS or Wasm build, so that is
 * the web targets (js and wasmJs).
 *
 * The contract is libsecp256k1's, as secp256k1-kmp exposes it: points come back as 65-byte
 * uncompressed encodings, and invalid input, or a result that is zero or the point at infinity,
 * throws. Which exception is the backend's.
 */
@InternalQuartzApi
interface Secp256k1Backend {
    fun pubkeyCreate(seckey: ByteArray): ByteArray

    /**
     * secp256k1-kmp hands a 33-byte [pubkey] back unchecked; [KotlinSecp256k1Backend] also checks
     * that it is on the curve.
     */
    fun pubKeyCompress(pubkey: ByteArray): ByteArray

    fun secKeyVerify(seckey: ByteArray): Boolean

    fun signSchnorr(
        data: ByteArray,
        seckey: ByteArray,
        auxrand32: ByteArray?,
    ): ByteArray

    fun verifySchnorr(
        signature: ByteArray,
        data: ByteArray,
        pub: ByteArray,
    ): Boolean

    fun privKeyNegate(privkey: ByteArray): ByteArray

    fun privKeyTweakAdd(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray

    fun privKeyTweakMul(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray

    fun pubKeyNegate(pubkey: ByteArray): ByteArray

    fun pubKeyTweakAdd(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray

    fun pubKeyTweakMul(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray

    fun pubKeyCombine(pubkeys: Array<ByteArray>): ByteArray
}

/** This platform's [Secp256k1Backend]: libsecp256k1 wherever secp256k1-kmp builds. */
@InternalQuartzApi
expect val secp256k1Backend: Secp256k1Backend
