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
package com.vitorpamplona.quartz.nip5fSocketSigner.client

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapRequestBuilder
import com.vitorpamplona.quartz.nip57Zaps.ZapDecryptingSigner
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.AnonTag
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fError
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fException
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSignerUnavailableException
import kotlinx.coroutines.CancellationException

/**
 * A [NostrSigner] backed by a NIP-5F local signer: every request names [pubKey], the account the
 * user picked when this client logged in with [Nip5fClient.getPublicKey].
 *
 * Signed events are checked before they are returned: valid, and the template asked for, signed
 * by [pubKey] (an unsigned private zap, which a throwaway key signs by design, only for its kind).
 * NIP-5F errors become [SignerExceptions]: `5` (declined) is
 * [SignerExceptions.ManuallyUnauthorizedException], `4` (logged out) and `10` are
 * [SignerExceptions.CouldNotPerformException], `2` is
 * [SignerExceptions.UnsupportedMethodException], and no signer on the socket is
 * [SignerExceptions.SignerNotFoundException].
 */
class NostrSignerSocket(
    pubKey: HexKey,
    val client: Nip5fClient,
) : NostrSigner(pubKey),
    ZapDecryptingSigner {
    override fun isWriteable(): Boolean = true

    override fun hasForegroundSupport(): Boolean = false

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        val event = call("sign") { client.signEvent(createdAt, kind, tags, content, pubKey) }
        if (!event.verify()) throw SignerExceptions.CouldNotPerformException("The local signer returned an invalid event")
        if (event.kind != kind) throw SignerExceptions.CouldNotPerformException("The local signer signed a different kind")
        // An unsigned private zap is signed by a throwaway key, with its content and tags
        // rewritten, by design (NIP-57 Appendix).
        val anonymous = kind == ZapRequestEvent.KIND && tags.any(AnonTag::isUnsignedPrivate)
        if (!anonymous) {
            if (event.pubKey != pubKey) throw SignerExceptions.CouldNotPerformException("The local signer signed as another account")
            // Otherwise this would publish whatever the signer chose to sign, under this account.
            if (event.createdAt != createdAt || event.content != content || !event.tags.contentDeepEquals(tags)) {
                throw SignerExceptions.CouldNotPerformException("The local signer signed a different event than the one asked")
            }
        }
        @Suppress("UNCHECKED_CAST")
        return event as? T ?: throw SignerExceptions.CouldNotPerformException("The local signer returned an unexpected event type")
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = call("NIP-04 encrypt") { client.nip04Encrypt(toPublicKey, plaintext, pubKey) }

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = call("NIP-04 decrypt") { client.nip04Decrypt(fromPublicKey, ciphertext, pubKey) }

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = call("NIP-44 encrypt") { client.nip44Encrypt(toPublicKey, plaintext, pubKey) }

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = call("NIP-44 decrypt") { client.nip44Decrypt(fromPublicKey, ciphertext, pubKey) }

    override suspend fun decryptPrivateZap(event: ZapRequestEvent): PrivateZapEvent {
        if (event.zappedAuthor().firstOrNull() != pubKey) {
            throw SignerExceptions.CouldNotPerformException("Local (NIP-5F) signers can only decrypt private zaps sent to this user")
        }
        return PrivateZapRequestBuilder().decryptReceivedZapEvent(event, this)
    }

    @Deprecated(
        "Use the decryptPrivateZap extension. Removed in 3.0.0.",
        ReplaceWith("decryptPrivateZap(event)", "com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap"),
    )
    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = decryptPrivateZap(event)

    @Deprecated(
        "Use the deriveEncryptionKey extension. Removed in 3.0.0.",
        ReplaceWith("deriveEncryptionKey(nonce)", "com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey"),
    )
    override suspend fun deriveKey(nonce: HexKey): HexKey = throw SignerExceptions.UnsupportedMethodException("Local (NIP-5F) signers do not support key derivation")

    @Deprecated(
        "Use the signOnchainPsbt extension. Removed in 3.0.0.",
        ReplaceWith("signOnchainPsbt(psbtHex)", "com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt"),
    )
    override suspend fun signPsbt(psbtHex: String): String = throw SignerExceptions.UnsupportedMethodException("Local (NIP-5F) signers do not support sign_psbt")

    /** True when the signer still has this client logged in to [pubKey]. */
    suspend fun isLoggedIn(): Boolean = call("ping") { client.ping(pubKey) }

    /** Logs out of [pubKey] on the signer. */
    suspend fun logout(): Boolean = call("logout") { client.disconnect(pubKey) }

    private suspend fun <R> call(
        title: String,
        block: suspend () -> R,
    ): R =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw convert(title, e)
        }

    companion object {
        fun convert(
            title: String,
            e: Exception,
        ): Exception =
            when (e) {
                is SignerExceptions -> {
                    e
                }

                is Nip5fException -> {
                    when (e.code) {
                        Nip5fError.DECLINED -> SignerExceptions.ManuallyUnauthorizedException("$title: ${e.error.message}", e)
                        Nip5fError.METHOD_NOT_SUPPORTED -> SignerExceptions.UnsupportedMethodException("$title: ${e.error.message}", e)
                        else -> SignerExceptions.CouldNotPerformException("$title: ${e.error.message}", e)
                    }
                }

                is Nip5fTimeoutException -> {
                    SignerExceptions.TimedOutException("$title: the local signer did not answer", e)
                }

                is Nip5fSignerUnavailableException -> {
                    SignerExceptions.SignerNotFoundException("$title: no local signer at ${e.path}", e)
                }

                else -> {
                    SignerExceptions.CouldNotPerformException("$title: ${e.message}", e)
                }
            }
    }
}
