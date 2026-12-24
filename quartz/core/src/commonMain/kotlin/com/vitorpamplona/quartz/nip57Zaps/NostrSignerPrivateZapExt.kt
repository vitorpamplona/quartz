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

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

/**
 * The private zap [event] hides, opened by whoever can: the [ZapDecryptingSigner] this signer
 * (or the one it decorates) is, else its local key. A signer that has neither throws
 * [SignerExceptions.UnsupportedMethodException].
 *
 * Replaces the `NostrSigner.decryptZapEvent` member, which 3.0.0 removes. Until then a signer
 * that still overrides that member answers through it.
 */
suspend fun NostrSigner.decryptPrivateZap(event: ZapRequestEvent): PrivateZapEvent {
    decryptPrivateZapOrNull(event)?.let { return it }
    // A signer compiled against an older 2.x overrides the member; in 3.0.0 this throws instead.
    @Suppress("DEPRECATION")
    return decryptZapEvent(event)
}

/** [decryptPrivateZap] by a capability or the local key; null when this signer has neither. */
internal suspend fun NostrSigner.decryptPrivateZapOrNull(event: ZapRequestEvent): PrivateZapEvent? {
    capability<ZapDecryptingSigner>()?.let { return it.decryptPrivateZap(event) }
    capability<NostrSignerInternal>()?.let { local ->
        if (!event.isPrivateZap()) throw SignerExceptions.NothingToDecrypt()
        return local.runWrapErrors { local.signerSync.decryptPrivateZap(event) }
    }
    return null
}

/**
 * The private zap [event] hides, opened with this key: as its recipient, or as its sender, whose
 * per-zap key is derived from this private key.
 */
fun NostrSignerSync.decryptPrivateZap(event: ZapRequestEvent): PrivateZapEvent = PrivateZapRequestBuilder().decryptZapEvent(event, this)
