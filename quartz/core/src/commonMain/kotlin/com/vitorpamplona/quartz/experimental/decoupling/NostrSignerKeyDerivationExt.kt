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
package com.vitorpamplona.quartz.experimental.decoupling

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.KeyDerivingSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

/**
 * The private key derived from this account's key and [nonce] ([EncryptionKeyDerivation]), as
 * hex: the legacy `["n", key, nonce]` keys of decoupled encryption. Derived by whoever can: the
 * [KeyDerivingSigner] this signer (or the one it decorates) is, else its local key. A signer that
 * has neither throws [SignerExceptions.UnsupportedMethodException]; a read-only one,
 * [SignerExceptions.ReadOnlyException].
 *
 * Replaces the `NostrSigner.deriveKey` member, which 3.0.0 removes. Until then a signer that
 * still overrides that member answers through it.
 */
suspend fun NostrSigner.deriveEncryptionKey(nonce: HexKey): HexKey {
    deriveEncryptionKeyOrNull(nonce)?.let { return it }
    // A signer compiled against an older 2.x overrides the member; in 3.0.0 this throws instead.
    @Suppress("DEPRECATION")
    return deriveKey(nonce)
}

/** [deriveEncryptionKey] by a capability or the local key; null when this signer has neither. */
internal suspend fun NostrSigner.deriveEncryptionKeyOrNull(nonce: HexKey): HexKey? {
    capability<KeyDerivingSigner>()?.let { return it.deriveEncryptionKey(nonce) }
    capability<NostrSignerInternal>()?.let { local ->
        return local.runWrapErrors { local.signerSync.deriveEncryptionKey(nonce) }
    }
    return null
}

/** The private key derived from this key and [nonce] ([EncryptionKeyDerivation]), as hex. */
fun NostrSignerSync.deriveEncryptionKey(nonce: HexKey): HexKey {
    val privKey = keyPair.privKey ?: throw SignerExceptions.ReadOnlyException()
    return EncryptionKeyDerivation.derivePrivateKey(privKey, nonce.hexToByteArray()).toHexKey()
}
