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
package com.vitorpamplona.quartz.nip07BrowserSigner

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip04Dm.crypto.EncryptedInfo
import com.vitorpamplona.quartz.nip44Encryption.Nip44
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapRequestBuilder
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.AnonTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A [NostrSigner] backed by a NIP-07 browser extension (`window.nostr`).
 *
 * [connect] is the login: it asks the extension for the account. The constructor restores a saved
 * login without asking. Each request waits a moment for an extension that has not injected yet
 * ([awaitAvailable]), then fails with [SignerExceptions.SignerNotFoundException].
 *
 * NIP-07 requests don't say which account they are for: the extension uses whichever is active, and
 * the user can switch it at any time. So nothing it answers is taken on faith:
 * - a signed event must be valid, by [pubKey], and exactly the template asked for;
 * - what comes back from an encryption must be a ciphertext, and the extension must still be on
 *   [pubKey] afterwards, or a private list would be saved in a form this account can't open. The
 *   same goes for a NIP-04 decryption, which a wrong key can pass with garbage. NIP-44
 *   authenticates its payload, so there only a failure needs the check.
 *
 * On another account a request fails with a [SignerExceptions.CouldNotPerformException] caused by
 * [Nip07Exception.AccountChanged].
 *
 * Refusals are [SignerExceptions.ManuallyUnauthorizedException], as far as the extension's error
 * text tells one from a failure: NIP-07 has no error codes. An extension without the optional
 * NIP-04 or NIP-44 functions gives [SignerExceptions.UnsupportedMethodException].
 *
 * Requests are independent: none waits for another, so a prompt left open holds nothing else up,
 * and [timeoutMs] ends each one, since many extensions never answer once their prompt is closed.
 * NIP-07 can't withdraw a request: after a timeout or a cancellation the prompt may stay on screen,
 * and its answer is dropped.
 */
class NostrSignerNip07(
    pubKey: HexKey,
    val bridge: Nip07Bridge,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : NostrSigner(pubKey.lowercase()) {
    override fun isWriteable(): Boolean = true

    override fun hasForegroundSupport(): Boolean = true

    /** The extension's account now, which is not [pubKey] once the user switched it. May prompt. */
    suspend fun getPublicKey(): HexKey = readPublicKey(bridge, timeoutMs)

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        // Signers that know NIP-57's private zaps replace this template with an encrypted one under
        // a throwaway key. An extension would sign it as is, and name the user it is to hide.
        if (kind == ZapRequestEvent.KIND && tags.any(AnonTag::isUnsignedPrivate)) {
            val cause = Nip07Exception.PrivateZapNotSupported()
            throw SignerExceptions.UnsupportedMethodException(cause.message.orEmpty(), cause)
        }

        val template = EventTemplate<Event>(createdAt, kind, tags, content).toJson()
        val event = parseEvent(request(bridge, "Could not sign", timeoutMs) { bridge.signEvent(template) })

        if (!event.verify()) throw SignerExceptions.CouldNotPerformException("Could not sign: The browser extension returned an invalid event")
        if (event.pubKey != pubKey) throw accountChanged("Could not sign", event.pubKey)
        if (event.kind != kind || event.createdAt != createdAt || event.content != content || !event.tags.contentDeepEquals(tags)) {
            throw SignerExceptions.CouldNotPerformException("Could not sign: The browser extension signed a different event than the one asked")
        }

        @Suppress("UNCHECKED_CAST")
        return event as? T ?: throw SignerExceptions.CouldNotPerformException("Could not sign: The browser extension returned an unexpected event type")
    }

    private fun parseEvent(json: String): Event =
        try {
            Event.fromJson(json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignerExceptions.CouldNotPerformException("Could not sign: The browser extension did not return an event", e)
        }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String {
        if (plaintext.isBlank()) return ""
        val ciphertext = request(bridge, ENCRYPT, timeoutMs) { bridge.nip04Encrypt(toPublicKey, plaintext) }
        if (!EncryptedInfo.isNIP04(ciphertext)) throw notEncrypted("NIP-04")
        checkAccount(ENCRYPT)
        return ciphertext
    }

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        if (ciphertext.isBlank()) throw SignerExceptions.NothingToDecrypt()
        val plaintext = request(bridge, DECRYPT, timeoutMs) { bridge.nip04Decrypt(fromPublicKey, ciphertext) }
        checkAccount(DECRYPT)
        return plaintext
    }

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String {
        if (plaintext.isBlank()) return ""
        val ciphertext = request(bridge, ENCRYPT, timeoutMs) { bridge.nip44Encrypt(toPublicKey, plaintext) }
        if (!Nip44.isV2Payload(ciphertext)) throw notEncrypted("NIP-44")
        checkAccount(ENCRYPT)
        return ciphertext
    }

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        if (ciphertext.isBlank()) throw SignerExceptions.NothingToDecrypt()
        return try {
            request(bridge, DECRYPT, timeoutMs) { bridge.nip44Decrypt(fromPublicKey, ciphertext) }
        } catch (e: SignerExceptions.CouldNotPerformException) {
            // Another account can't open it either: tell that from a payload that is not for this one.
            checkAccount(DECRYPT)
            throw e
        }
    }

    /**
     * NIP-07 has no private-zap function, but the recipient can open one with `nip04.decrypt`. The
     * sender's copy is keyed by a hash of their raw private key, which an extension never reveals.
     */
    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent {
        if (event.zappedAuthor().firstOrNull() != pubKey) {
            throw SignerExceptions.CouldNotPerformException("Browser (NIP-07) signers can only decrypt private zaps sent to this user")
        }
        return PrivateZapRequestBuilder().decryptReceivedZapEvent(event, this)
    }

    override suspend fun deriveKey(nonce: HexKey): HexKey = throw SignerExceptions.UnsupportedMethodException("Browser (NIP-07) signers do not support key derivation")

    override suspend fun signPsbt(psbtHex: String): String = throw SignerExceptions.UnsupportedMethodException("Browser (NIP-07) signers do not support sign_psbt")

    private suspend fun checkAccount(title: String) {
        val active = getPublicKey()
        if (active != pubKey) throw accountChanged(title, active)
    }

    private fun accountChanged(
        title: String,
        active: HexKey,
    ): SignerExceptions {
        val cause = Nip07Exception.AccountChanged(pubKey, active)
        return SignerExceptions.CouldNotPerformException("$title: ${cause.message}", cause)
    }

    private fun notEncrypted(scheme: String) = SignerExceptions.CouldNotPerformException("$ENCRYPT: The browser extension did not return a $scheme ciphertext")

    companion object {
        /** Long enough to read a prompt and unlock an extension. */
        const val DEFAULT_TIMEOUT_MS = 120_000L

        private const val ENCRYPT = "Could not encrypt"
        private const val DECRYPT = "Could not decrypt"

        /** How the extensions word a refusal ("denied", "User rejected", "Prompt was closed", …). */
        private val REFUSALS = listOf("denied", "reject", "declin", "refuse", "cancel", "prompt was closed", "unauthorized", "not authorized", "not allowed")

        /**
         * Logs in: asks the extension for its account, which may prompt, and returns a signer for it.
         * Throws the [SignerExceptions] of any other request, among them
         * [SignerExceptions.SignerNotFoundException] when there is no extension.
         */
        suspend fun connect(
            bridge: Nip07Bridge,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ): NostrSignerNip07 = NostrSignerNip07(readPublicKey(bridge, timeoutMs), bridge, timeoutMs)

        private suspend fun readPublicKey(
            bridge: Nip07Bridge,
            timeoutMs: Long,
        ): HexKey {
            val pubKey = request(bridge, "Could not get public key", timeoutMs) { bridge.getPublicKey() }
            if (!pubKey.isValid()) throw SignerExceptions.CouldNotPerformException("Could not get public key: The browser extension did not return a hex key")
            return pubKey.lowercase()
        }

        private suspend fun request(
            bridge: Nip07Bridge,
            title: String,
            timeoutMs: Long,
            block: suspend () -> String,
        ): String =
            try {
                // An extension may inject itself after the app restored a login and its first requests.
                bridge.awaitAvailable()
                withTimeoutOrNull(timeoutMs) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw convert(title, e)
            } ?: throw SignerExceptions.TimedOutException("$title: User didn't accept or reject in time.")

        private fun convert(
            title: String,
            e: Exception,
        ): SignerExceptions {
            val message = "$title: ${e.message}"
            return when (e) {
                is SignerExceptions -> e
                is Nip07Exception.NotAvailable -> SignerExceptions.SignerNotFoundException(message, e)
                is Nip07Exception.MethodNotSupported -> SignerExceptions.UnsupportedMethodException(message, e)
                is Nip07Exception.Failed if REFUSALS.any { message.contains(it, ignoreCase = true) } -> SignerExceptions.ManuallyUnauthorizedException(message, e)
                else -> SignerExceptions.CouldNotPerformException(message, e)
            }
        }
    }
}
