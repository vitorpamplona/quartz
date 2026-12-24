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

/**
 * A signer that opens private zaps over its own protocol (NIP-55's `decrypt_zap_event`), or a
 * decorator that wants to see each call. [decryptPrivateZap] finds it through
 * [com.vitorpamplona.quartz.nip01Core.signers.NostrSigner.capability]; a signer holding its key
 * needs nothing, the extension decrypts with it.
 */
interface ZapDecryptingSigner {
    /**
     * The private zap [event] hides, checked against it (`PrivateZapRequestBuilder.checkDecrypted`).
     * Throws [com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions] when this signer can't.
     */
    suspend fun decryptPrivateZap(event: ZapRequestEvent): PrivateZapEvent
}
