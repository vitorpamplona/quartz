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
package com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.SilentPaymentSigner

/**
 * Whether [silentPaymentShare] works with this signer, so a wallet can offer BIP-352 silent
 * payments before it tries one: what the [SilentPaymentSigner] this signer (or the one it
 * decorates) is says, else whether it holds its private key.
 *
 * Replaces the `NostrSigner.supportsSilentPayments` member, which 3.0.0 removes. Until then a
 * signer that still overrides that member answers through it.
 */
fun NostrSigner.supportsSilentPaymentShare(): Boolean {
    supportsSilentPaymentShareOrNull()?.let { return it }
    // A signer compiled against an older 2.x overrides the member; in 3.0.0 this returns false instead.
    @Suppress("DEPRECATION")
    return supportsSilentPayments()
}

/** [supportsSilentPaymentShare] by a capability or the local key; null when this signer has neither. */
internal fun NostrSigner.supportsSilentPaymentShareOrNull(): Boolean? {
    capability<SilentPaymentSigner>()?.let { return it.supportsSilentPaymentShare() }
    capability<NostrSignerInternal>()?.let { return it.keyPair.privKey != null }
    return null
}

/**
 * The BIP-352 ECDH share of this account's NIP-BC wallet with a silent payment recipient's
 * [scanKey] (33-byte compressed point): `d·B_scan`, `d` being the private key of the Taproot
 * output this account's pubkey derives, with even y. 33 bytes, compressed.
 *
 * It is the one step of paying a silent payment address that needs the key, so the key never
 * leaves the signer (see [SilentPayments.outputKeysForWallet]). Given by whoever can: the
 * [SilentPaymentSigner] this signer (or the one it decorates) is, else its local key. A signer
 * that has neither throws [SignerExceptions.UnsupportedMethodException]; a read-only one,
 * [SignerExceptions.ReadOnlyException].
 *
 * Replaces the `NostrSigner.silentPaymentEcdhShare` member, which 3.0.0 removes. Until then a
 * signer that still overrides that member answers through it.
 */
suspend fun NostrSigner.silentPaymentShare(scanKey: ByteArray): ByteArray {
    silentPaymentShareOrNull(scanKey)?.let { return it }
    // A signer compiled against an older 2.x overrides the member; in 3.0.0 this throws instead.
    @Suppress("DEPRECATION")
    return silentPaymentEcdhShare(scanKey)
}

/** [silentPaymentShare] by a capability or the local key; null when this signer has neither. */
internal suspend fun NostrSigner.silentPaymentShareOrNull(scanKey: ByteArray): ByteArray? {
    capability<SilentPaymentSigner>()?.let { return it.silentPaymentShare(scanKey) }
    capability<NostrSignerInternal>()?.let { local ->
        return local.runWrapErrors { local.signerSync.silentPaymentShare(scanKey) }
    }
    return null
}

/** The BIP-352 ECDH share of this key's NIP-BC wallet with [scanKey]: see [NostrSigner.silentPaymentShare]. */
fun NostrSignerSync.silentPaymentShare(scanKey: ByteArray): ByteArray {
    val privKey = keyPair.privKey ?: throw SignerExceptions.ReadOnlyException()
    return SilentPayments.walletEcdhShare(privKey, scanKey)
}
