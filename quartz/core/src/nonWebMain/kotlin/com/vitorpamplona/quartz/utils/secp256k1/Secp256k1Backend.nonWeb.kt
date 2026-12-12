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
import fr.acinq.secp256k1.Secp256k1

@InternalQuartzApi
actual val secp256k1Backend: Secp256k1Backend = LibSecp256k1Backend

/** [Secp256k1Backend] on libsecp256k1, through ACINQ's secp256k1-kmp: constant-time. */
internal object LibSecp256k1Backend : Secp256k1Backend {
    private val lib = Secp256k1.get()

    override fun pubkeyCreate(seckey: ByteArray): ByteArray = lib.pubkeyCreate(seckey)

    override fun pubKeyCompress(pubkey: ByteArray): ByteArray = lib.pubKeyCompress(pubkey)

    override fun secKeyVerify(seckey: ByteArray): Boolean = lib.secKeyVerify(seckey)

    override fun signSchnorr(
        data: ByteArray,
        seckey: ByteArray,
        auxrand32: ByteArray?,
    ): ByteArray = lib.signSchnorr(data, seckey, auxrand32)

    override fun verifySchnorr(
        signature: ByteArray,
        data: ByteArray,
        pub: ByteArray,
    ): Boolean = lib.verifySchnorr(signature, data, pub)

    override fun privKeyNegate(privkey: ByteArray): ByteArray = lib.privKeyNegate(privkey)

    override fun privKeyTweakAdd(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = lib.privKeyTweakAdd(privkey, tweak)

    override fun privKeyTweakMul(
        privkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = lib.privKeyTweakMul(privkey, tweak)

    override fun pubKeyNegate(pubkey: ByteArray): ByteArray = lib.pubKeyNegate(pubkey)

    override fun pubKeyTweakAdd(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = lib.pubKeyTweakAdd(pubkey, tweak)

    override fun pubKeyTweakMul(
        pubkey: ByteArray,
        tweak: ByteArray,
    ): ByteArray = lib.pubKeyTweakMul(pubkey, tweak)

    override fun pubKeyCombine(pubkeys: Array<ByteArray>): ByteArray = lib.pubKeyCombine(pubkeys)
}
