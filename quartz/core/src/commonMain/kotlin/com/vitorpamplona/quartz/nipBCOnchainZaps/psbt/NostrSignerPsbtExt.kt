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
package com.vitorpamplona.quartz.nipBCOnchainZaps.psbt

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.OnchainPsbtSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

/**
 * NIP-BC `sign_psbt`: signs the key-path P2TR inputs of [psbtHex] this account's key controls
 * and returns the updated PSBT as lowercase hex. It adds `PSBT_IN_TAP_KEY_SIG` records and does
 * not finalize the PSBT: finalization and broadcast are the client's.
 *
 * Signed by whoever can: the [OnchainPsbtSigner] this signer (or the one it decorates) is, else
 * its local key. A signer that has neither throws [SignerExceptions.UnsupportedMethodException];
 * a read-only one, [SignerExceptions.ReadOnlyException].
 *
 * Replaces the `NostrSigner.signPsbt` member, which 3.0.0 removes. Until then a signer that still
 * overrides that member answers through it.
 */
suspend fun NostrSigner.signOnchainPsbt(psbtHex: String): String {
    signOnchainPsbtOrNull(psbtHex)?.let { return it }
    // A signer compiled against an older 2.x overrides the member; in 3.0.0 this throws instead.
    @Suppress("DEPRECATION")
    return signPsbt(psbtHex)
}

/** [signOnchainPsbt] by a capability or the local key; null when this signer has neither. */
internal suspend fun NostrSigner.signOnchainPsbtOrNull(psbtHex: String): String? {
    capability<OnchainPsbtSigner>()?.let { return it.signOnchainPsbt(psbtHex) }
    capability<NostrSignerInternal>()?.let { local ->
        return local.runWrapErrors { local.signerSync.signOnchainPsbt(psbtHex) }
    }
    return null
}

/**
 * NIP-BC `sign_psbt` with this key: signs the key-path P2TR inputs of [psbtHex] it controls and
 * returns the updated (not finalized) PSBT as lowercase hex.
 */
fun NostrSignerSync.signOnchainPsbt(psbtHex: String): String {
    val privKey = keyPair.privKey ?: throw SignerExceptions.ReadOnlyException()
    val psbt = Psbt.parse(psbtHex)
    PsbtSigner.signKeyPathInputs(psbt, privKey)
    return psbt.toHex()
}
