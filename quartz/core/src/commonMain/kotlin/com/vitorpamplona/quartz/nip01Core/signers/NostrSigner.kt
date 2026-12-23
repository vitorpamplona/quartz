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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip04Dm.crypto.EncryptedInfo
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent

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

    abstract suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent

    abstract suspend fun deriveKey(nonce: HexKey): HexKey

    /**
     * NIP-BC `sign_psbt`: sign the key-path P2TR inputs of [psbtHex] that this
     * signer's key controls and return the updated PSBT as lowercase hex.
     *
     * The signer adds `PSBT_IN_TAP_KEY_SIG` records; it does NOT finalize the
     * PSBT — finalization and broadcast are the client's responsibility.
     *
     * Throws [SignerExceptions.UnsupportedMethodException] for signer kinds
     * that have not implemented the method yet (remote NIP-46 bunkers, NIP-55
     * external signers that predate `sign_psbt` support).
     */
    abstract suspend fun signPsbt(psbtHex: String): String

    /**
     * Whether [silentPaymentEcdhShare] works with this signer, so a wallet can offer BIP-352
     * silent payments before it tries one. A decorator forwards both.
     */
    open fun supportsSilentPayments(): Boolean = false

    /**
     * The BIP-352 ECDH share of this account's NIP-BC wallet with a silent payment recipient's
     * [scanKey] (33-byte compressed point): `d·B_scan`, `d` being the private key of the Taproot
     * output this account's pubkey derives, with even y. 33 bytes, compressed.
     *
     * It is the one step of paying a silent payment address that needs the key, so the key never
     * leaves the signer (see `SilentPayments.outputKeysForWallet`). Throws
     * [SignerExceptions.UnsupportedMethodException] from a signer kind without it, and
     * [SignerExceptions.ReadOnlyException] from one that holds no private key.
     */
    open suspend fun silentPaymentEcdhShare(scanKey: ByteArray): ByteArray = throw SignerExceptions.UnsupportedMethodException("This signer does not support silent payments")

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
