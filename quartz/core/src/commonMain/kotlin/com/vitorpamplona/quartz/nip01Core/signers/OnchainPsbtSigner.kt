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
package com.vitorpamplona.quartz.nip01Core.signers

/**
 * A signer that signs NIP-BC PSBTs over its own protocol (NIP-55's `sign_psbt`), or a decorator
 * that wants to see each call. `nipBCOnchainZaps.psbt.signOnchainPsbt` finds it through
 * [NostrSigner.capability]; a signer holding its key needs nothing, the extension signs with it.
 *
 * Its signature names no Bitcoin type, so it stays in core when the PSBT engine leaves it.
 */
interface OnchainPsbtSigner {
    /**
     * Signs the key-path P2TR inputs of [psbtHex] this account's key controls, adding
     * `PSBT_IN_TAP_KEY_SIG` records, and returns the PSBT, not finalized, as lowercase hex.
     */
    suspend fun signOnchainPsbt(psbtHex: String): String
}
