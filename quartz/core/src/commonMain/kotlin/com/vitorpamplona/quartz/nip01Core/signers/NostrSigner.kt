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

import com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey
import com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKeyOrNull
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip04Dm.crypto.EncryptedInfo
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap
import com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZapOrNull
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbtOrNull
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShareOrNull
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShare
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShareOrNull
import kotlin.reflect.KClass
import kotlin.reflect.safeCast

abstract class NostrSigner(
    pubKey: HexKey,
) {
    /**
     * The account's own identity pubkey. `open` because a NIP-46 remote signer resolves it
     * from the bunker (`get_public_key`) rather than from a local key it holds — see
     * `NostrSignerRemote`, whose transport keypair is deliberately NOT the user identity.
     */
    open val pubKey: HexKey = pubKey

    abstract fun isWriteable(): Boolean

    /**
     * True when each sign, encrypt or decrypt is a round trip to another process or device (a
     * NIP-46 bunker), so a caller about to launch many at once paces them (see `NIP17Factory`).
     * Signers that hold their key answer false. A decorator forwards it.
     */
    open fun isRemote(): Boolean = false

    /**
     * The signer this one decorates and forwards to (`PoWNostrSigner`, `NostrSignerWithClientTag`),
     * or null for a signer that answers by itself. [capability] looks through it, so a decorator
     * that names its inner signer here carries every capability of it that it doesn't implement
     * itself, including ones from modules it doesn't know.
     */
    open fun decoratedSigner(): NostrSigner? = null

    /**
     * What answers requests of [type] for this signer: the signer itself when it is one, else
     * whatever the signer it decorates ([decoratedSigner]) has, else null. App features ask for
     * theirs this way (`ZapDecryptingSigner`, [OnchainPsbtSigner], [SilentPaymentSigner],
     * [KeyDerivingSigner]), and for [NostrSignerInternal] to reach a local key through
     * decorators. A signer may return another object that answers for it, or null to hide one.
     */
    open fun <T : Any> capability(type: KClass<T>): T? = type.safeCast(this) ?: decoratedSigner()?.capability(type)

    /** [capability] of [T]. */
    inline fun <reified T : Any> capability(): T? = capability(T::class)

    suspend fun <T : Event> sign(ev: EventTemplate<T>): T = sign(ev.createdAt, ev.kind, ev.tags, ev.content)

    /**
     * The tags [sign] signs when given [tags]: these, unless this signer stamps its own (a NIP-89
     * client tag, see `NostrSignerWithClientTag`). They are hashed into the id, so code that must
     * know an id before signing, or never signs (a NIP-59 rumor), builds on them. A decorator that
     * forwards [sign] to another signer forwards this too.
     */
    open fun finalTags(tags: Array<Array<String>>): Array<Array<String>> = tags

    abstract suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T

    abstract suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String

    abstract suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String

    abstract suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String

    abstract suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String

    /**
     * [nip44Decrypt] of a ciphertext from a key used once, such as a gift wrap's throwaway key. A
     * signer holding the private key may skip caching the conversation key, which could only evict
     * a real peer's. Remote signers decrypt as [nip44Decrypt] does.
     */
    open suspend fun nip44DecryptOnce(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = nip44Decrypt(ciphertext, fromPublicKey)

    /**
     * Opens a private zap. Abstract until 2.38; it now answers through the `ZapDecryptingSigner`
     * capability or the local key, else through the signer this one decorates. A signer that
     * opens zaps over its own protocol implements `ZapDecryptingSigner` instead of overriding it.
     */
    @Deprecated(
        "Use the decryptPrivateZap extension; a signer implements ZapDecryptingSigner. Removed in 3.0.0.",
        ReplaceWith("decryptPrivateZap(event)", "com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap"),
    )
    open suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent =
        decryptPrivateZapOrNull(event)
            ?: decoratedSigner()?.decryptPrivateZap(event)
            ?: throw SignerExceptions.UnsupportedMethodException("This signer does not decrypt private zaps")

    /**
     * Derives a decoupled-encryption key. Abstract until 2.38; it now answers through the
     * [KeyDerivingSigner] capability or the local key, else through the signer this one
     * decorates.
     */
    @Deprecated(
        "Use the deriveEncryptionKey extension; a signer implements KeyDerivingSigner. Removed in 3.0.0.",
        ReplaceWith("deriveEncryptionKey(nonce)", "com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey"),
    )
    open suspend fun deriveKey(nonce: HexKey): HexKey =
        deriveEncryptionKeyOrNull(nonce)
            ?: decoratedSigner()?.deriveEncryptionKey(nonce)
            ?: throw SignerExceptions.UnsupportedMethodException("This signer does not derive keys")

    /**
     * NIP-BC `sign_psbt`. Abstract until 2.38; it now answers through the [OnchainPsbtSigner]
     * capability or the local key, else through the signer this one decorates.
     */
    @Deprecated(
        "Use the signOnchainPsbt extension; a signer implements OnchainPsbtSigner. Removed in 3.0.0.",
        ReplaceWith("signOnchainPsbt(psbtHex)", "com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt"),
    )
    open suspend fun signPsbt(psbtHex: String): String =
        signOnchainPsbtOrNull(psbtHex)
            ?: decoratedSigner()?.signOnchainPsbt(psbtHex)
            ?: throw SignerExceptions.UnsupportedMethodException("This signer does not support sign_psbt")

    /**
     * Whether [silentPaymentEcdhShare] works with this signer: the [SilentPaymentSigner]
     * capability's answer, else whether it holds its local key, else the signer this one
     * decorates'.
     */
    @Deprecated(
        "Use the supportsSilentPaymentShare extension; a signer implements SilentPaymentSigner. Removed in 3.0.0.",
        ReplaceWith("supportsSilentPaymentShare()", "com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShare"),
    )
    open fun supportsSilentPayments(): Boolean =
        supportsSilentPaymentShareOrNull()
            ?: decoratedSigner()?.supportsSilentPaymentShare()
            ?: false

    /**
     * The BIP-352 ECDH share of this account's NIP-BC wallet with [scanKey]: the
     * [SilentPaymentSigner] capability's, else the local key's, else the signer this one
     * decorates'.
     */
    @Deprecated(
        "Use the silentPaymentShare extension; a signer implements SilentPaymentSigner. Removed in 3.0.0.",
        ReplaceWith("silentPaymentShare(scanKey)", "com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare"),
    )
    open suspend fun silentPaymentEcdhShare(scanKey: ByteArray): ByteArray =
        silentPaymentShareOrNull(scanKey)
            ?: decoratedSigner()?.silentPaymentShare(scanKey)
            ?: throw SignerExceptions.UnsupportedMethodException("This signer does not support silent payments")

    abstract fun hasForegroundSupport(): Boolean

    suspend fun decrypt(
        encryptedContent: String,
        fromPublicKey: HexKey,
    ): String {
        if (encryptedContent.isBlank()) throw SignerExceptions.NothingToDecrypt()

        return if (EncryptedInfo.isNIP04(encryptedContent)) {
            nip04Decrypt(encryptedContent, fromPublicKey)
        } else {
            nip44Decrypt(encryptedContent, fromPublicKey)
        }
    }
}
