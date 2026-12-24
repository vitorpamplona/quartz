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
package com.vitorpamplona.quartz.nip13Pow.signer

import com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip13Pow.tags.PoWTag
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShare

/**
 * A [NostrSigner] decorator that mines a NIP-13 proof of work into the unsigned
 * template before delegating to the wrapped signer. Because mining happens on the
 * pre-signature template it composes with every signer kind (local key, NIP-55
 * external app, NIP-46 bunker).
 *
 * Only events whose kind is in [kindsToMine] are mined; anything else (e.g. the
 * seal and rumor of a gift-wrapped flow) passes through untouched. Templates that
 * already carry a nonce tag are not mined again.
 *
 * [workers] parallel searches race over disjoint nonce slices (see
 * [PoWMiner.mine]); 1 keeps the historical single-threaded behavior.
 *
 * [refreshCreatedAt] keeps the timestamp current while mining, as NIP-13
 * recommends; null (the default) mines against the createdAt the caller passed
 * to [sign]. Only the mined kinds are affected — pass-through kinds always keep
 * their original timestamp.
 */
class PoWNostrSigner(
    val signer: NostrSigner,
    val desiredPoW: Int,
    val kindsToMine: Set<Int>,
    val isActive: () -> Boolean = { true },
    val workers: Int = 1,
    val refreshCreatedAt: (() -> Long)? = null,
) : NostrSigner(signer.pubKey) {
    override fun isWriteable(): Boolean = signer.isWriteable()

    /** The wrapped signer, so its capabilities (zap decryption, PSBT signing, …) are this one's. */
    override fun decoratedSigner(): NostrSigner = signer

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T =
        if (kind in kindsToMine && tags.none { PoWTag.hasTagWithContent(it) }) {
            val mined =
                PoWMiner.mine(
                    template = EventTemplate<T>(createdAt, kind, tags, content),
                    pubKey = pubKey,
                    desiredPoW = desiredPoW,
                    workers = workers,
                    isActive = isActive,
                    refreshCreatedAt = refreshCreatedAt,
                )
            signer.sign(mined.createdAt, mined.kind, mined.tags, mined.content)
        } else {
            signer.sign(createdAt, kind, tags, content)
        }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = signer.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = signer.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = signer.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = signer.nip44Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44DecryptOnce(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = signer.nip44DecryptOnce(ciphertext, fromPublicKey)

    @Deprecated(
        "Use the decryptPrivateZap extension. Removed in 3.0.0.",
        ReplaceWith("decryptPrivateZap(event)", "com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap"),
    )
    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = signer.decryptPrivateZap(event)

    @Deprecated(
        "Use the deriveEncryptionKey extension. Removed in 3.0.0.",
        ReplaceWith("deriveEncryptionKey(nonce)", "com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey"),
    )
    override suspend fun deriveKey(nonce: HexKey): HexKey = signer.deriveEncryptionKey(nonce)

    @Deprecated(
        "Use the signOnchainPsbt extension. Removed in 3.0.0.",
        ReplaceWith("signOnchainPsbt(psbtHex)", "com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt"),
    )
    override suspend fun signPsbt(psbtHex: String): String = signer.signOnchainPsbt(psbtHex)

    @Deprecated(
        "Use the supportsSilentPaymentShare extension. Removed in 3.0.0.",
        ReplaceWith("supportsSilentPaymentShare()", "com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShare"),
    )
    override fun supportsSilentPayments(): Boolean = signer.supportsSilentPaymentShare()

    @Deprecated(
        "Use the silentPaymentShare extension. Removed in 3.0.0.",
        ReplaceWith("silentPaymentShare(scanKey)", "com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare"),
    )
    override suspend fun silentPaymentEcdhShare(scanKey: ByteArray): ByteArray = signer.silentPaymentShare(scanKey)

    override fun hasForegroundSupport(): Boolean = signer.hasForegroundSupport()
}
