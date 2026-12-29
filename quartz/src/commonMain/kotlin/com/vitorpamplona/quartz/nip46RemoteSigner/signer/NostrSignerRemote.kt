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
package com.vitorpamplona.quartz.nip46RemoteSigner.signer

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.CaughtUpResume
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.DynamicSubscription
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestGetPublicKey
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestLogout
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestPing
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSwitchRelays
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapRequestBuilder
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ioDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException

class NostrSignerRemote(
    val signer: NostrSignerInternal,
    val remotePubkey: HexKey,
    relays: Set<NormalizedRelayUrl>,
    val client: INostrClient,
    val permissions: String? = null,
    val secret: String? = null,
    /**
     * Optional NIP-46 client metadata (name/url/image) advertised on the
     * `connect` request so the bunker can show who is asking to connect.
     */
    val clientMetadata: BunkerClientMetadata? = null,
    /**
     * Invoked with the authorization URL when the bunker answers with a NIP-46
     * `auth_url` challenge. Surface it (open a browser / print it); the pending
     * request keeps waiting for the real response.
     */
    val onAuthUrl: ((String) -> Unit)? = null,
    /** Invoked with each URL given to [onAuthUrl] once its request is over, answered or not. */
    val onAuthUrlSettled: ((String) -> Unit)? = null,
    /**
     * Invoked with the signer's new relays when [switchRelays] moves to them, so the caller can
     * save them (a `bunker://` address rebuilt with these relays reaches the signer next time).
     */
    val onRelaysSwitched: ((Set<NormalizedRelayUrl>) -> Unit)? = null,
) : NostrSigner(signer.pubKey) {
    /** Where this client reaches the signer: the address's relays until [switchRelays] moves them. */
    @Volatile
    var relays: Set<NormalizedRelayUrl> = relays
        private set

    /**
     * Relays a switch moved off, still listened on for one request window: a request sent there
     * before the switch is answered there.
     */
    @Volatile
    private var drainingRelays: Set<NormalizedRelayUrl> = emptySet()

    /** Relays [switchRelaysVerified] is trying, listened on so the answer to its ping is heard. */
    @Volatile
    private var trialRelays: Set<NormalizedRelayUrl> = emptySet()

    // The user's real identity, resolved from the bunker via `get_public_key`. The constructor
    // `signer` is the ephemeral NIP-46 TRANSPORT keypair, NOT the user — so until this is bound,
    // `pubKey` falls back to the transport key. Every self-encryption / self-authorship site keys
    // off `pubKey`, so leaving it as the transport key silently breaks private NIP-51 lists, NIP-37
    // drafts, Concord list decryption, etc. for bunker accounts. Bound either eagerly from a saved
    // identity ([bindUserPubkey]) or lazily by the first [getPublicKey] call.
    private var resolvedUserPubkey: HexKey? = null

    /**
     * The account identity. Returns the bunker-resolved user key once known, else the transport
     * key. Internal NIP-46 transport (the response-subscription `p` filter, request addressing)
     * deliberately uses `signer.pubKey`/`remotePubkey` directly and is unaffected by this.
     */
    override val pubKey: HexKey
        get() = resolvedUserPubkey ?: signer.pubKey

    /**
     * Bind the user's identity pubkey when it is already known (e.g. a persisted bunker account
     * reloaded from disk, or the CLI's stored identity) so `pubKey` is correct without a
     * `get_public_key` round-trip.
     */
    fun bindUserPubkey(userPubkey: HexKey) {
        resolvedUserPubkey = userPubkey.lowercase()
    }

    private val scope = CoroutineScope(ioDispatcher + SupervisorJob())

    private val manager =
        RemoteSignerManager(
            signer = signer,
            remoteKey = remotePubkey,
            relayList = relays,
            client = client,
            onAuthUrl = onAuthUrl,
            onAuthUrlSettled = onAuthUrlSettled,
        )

    private val subId = RandomInstance.randomChars(10)

    // Listening before the subscription, which sends its REQ as it is created: a relay already
    // connected can answer before [openSubscription], and the first request then waited for an EOSE
    // that had come and gone.
    private val answersOpen = AnswersOpen(client, subId).also { client.addConnectionListener(it) }

    // Dynamic: each refresh rebuilds the filter from [relays], which a relay switch changes.
    // `this.`: in an initializer the constructor parameter of the same name would win, and the
    // filter would stay on the address's relays forever.
    val subscription =
        DynamicSubscription(
            client,
            subId,
            {
                (this.relays + drainingRelays + trialRelays).associateWith {
                    listOf(
                        Filter(
                            kinds = listOf(NostrConnectEvent.KIND),
                            tags = mapOf("p" to listOf(signer.pubKey)),
                        ),
                    )
                }
            },
            CaughtUpResume(),
        ) { event ->
            if (event is NostrConnectEvent) {
                scope.launch {
                    // Incoming bunker responses come straight off the relay and are
                    // decrypted here on a fire-and-forget launch whose scope carries no
                    // CoroutineExceptionHandler. A malformed/hostile event (or a benign
                    // SignerExceptions from decryption) must not escape and crash the app.
                    try {
                        manager.newResponse(event)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SignerExceptions) {
                        Log.d("NostrSignerRemote") { "Could not decrypt bunker response ${event.id}: ${e.message}" }
                    } catch (e: Exception) {
                        Log.w("NostrSignerRemote", "Failed to process bunker response ${event.id}", e)
                    }
                }
            }
        }

    fun openSubscription() {
        manager.awaitAnswersOpen = answersOpen::await
        subscription.refresh()
    }

    fun closeSubscription() {
        subscription.close()
        client.removeConnectionListener(answersOpen)
        scope.cancel()
    }

    override fun isWriteable(): Boolean = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        val template =
            EventTemplate<Event>(
                createdAt = createdAt,
                kind = kind,
                tags = tags,
                content = content,
            )
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestSign(
                        event = template,
                    )
                },
                // Bound to this request: the template we asked for, under the user's key once known.
                parser = { SignResponse.parse(it, resolvedUserPubkey, template) },
            )

        if (result is SignerResult.RequestAddressed.Successful<SignResult>) {
            @Suppress("UNCHECKED_CAST")
            (result.result.event as? T)?.let {
                return it
            }
        }

        throw convertExceptions("Could not sign", result)
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestNip04Encrypt(
                        message = plaintext,
                        pubKey = toPublicKey,
                    )
                },
                parser = Nip04EncryptResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<EncryptionResult>) {
            return result.result.ciphertext
        }

        throw convertExceptions("Could not encrypt", result)
    }

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestNip04Decrypt(
                        ciphertext = ciphertext,
                        pubKey = fromPublicKey,
                    )
                },
                parser = Nip04DecryptResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<DecryptionResult>) {
            return result.result.plaintext
        }

        throw convertExceptions("Could not decrypt", result)
    }

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestNip44Encrypt(
                        message = plaintext,
                        pubKey = toPublicKey,
                    )
                },
                parser = Nip44EncryptResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<EncryptionResult>) {
            return result.result.ciphertext
        }

        throw convertExceptions("Could not encrypt", result)
    }

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestNip44Decrypt(
                        ciphertext = ciphertext,
                        pubKey = fromPublicKey,
                    )
                },
                parser = Nip44DecryptResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<DecryptionResult>) {
            return result.result.plaintext
        }

        throw convertExceptions("Could not decrypt", result)
    }

    suspend fun ping(): String {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestPing()
                },
                parser = PingResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<PingResult>) {
            return result.result.pong
        }

        throw convertExceptions("Could not ping", result)
    }

    /**
     * NIP-46 `switch_relays`: asks the signer whether it moved. NIP-46 asks clients to send it as
     * soon as they are connected. A new list moves this client's requests and response
     * subscription to it, and [onRelaysSwitched] hears it. Returns the new relays, or null when
     * the signer did not move. Throws like the other requests when it refuses or never answers
     * (a signer from before `switch_relays` rejects it as an unknown method).
     */
    suspend fun switchRelays(): Set<NormalizedRelayUrl>? = askForNewRelays()?.also { moveTo(it) }

    /**
     * [switchRelays] that moves only to relays the signer answers on. A signer may name relays this
     * client cannot reach (one on its own network, a dead one), and moving there would cut the
     * account off for good, since the caller saves the new list. So the new relays are tried first
     * with a `ping`, sent only there and waited for [timeoutMs]; any answer, a refusal included,
     * proves them. Until then every other request keeps using the current relays, and
     * [onRelaysSwitched] hears nothing.
     *
     * Returns the new relays, or null when the signer did not move or did not answer there: then
     * nothing changed. Throws as [switchRelays] does when the question itself fails.
     */
    suspend fun switchRelaysVerified(timeoutMs: Long = 15_000): Set<NormalizedRelayUrl>? {
        val newRelays = askForNewRelays() ?: return null
        trialRelays = newRelays
        try {
            subscription.refresh()
            val answer =
                withTimeoutOrNull(timeoutMs) {
                    manager.launchWaitAndParse(
                        bunkerRequestBuilder = { BunkerRequestPing() },
                        parser = PingResponse::parse,
                        // Sent twice: a relay just dialed can lose an answer to its own late REQ.
                        // The pause is a share of the timeout too, or a short one would end inside it.
                        attemptTimeout = timeoutMs / 2,
                        retryDelay = minOf(2_000L, timeoutMs / 8),
                    ) { newRelays }
                }
            if (answer == null || answer is SignerResult.RequestAddressed.TimedOut) {
                Log.w("NostrSignerRemote") { "The signer moved to ${newRelays.joinToString { it.url }} but does not answer there; staying on ${relays.joinToString { it.url }}" }
                return null
            }
            moveTo(newRelays)
            return newRelays
        } finally {
            trialRelays = emptySet()
            // Not after [closeSubscription], which would open it again for good.
            if (scope.isActive) subscription.refresh()
        }
    }

    /** The signer's relays when it names others than the current ones, else null. */
    private suspend fun askForNewRelays(): Set<NormalizedRelayUrl>? {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = { BunkerRequestSwitchRelays() },
                parser = SwitchRelaysResponse::parse,
            )

        if (result !is SignerResult.RequestAddressed.Successful<SwitchRelaysResult>) {
            throw convertExceptions("Could not switch relays", result)
        }

        return result.result.relays?.takeIf { it != relays }
    }

    private fun moveTo(newRelays: Set<NormalizedRelayUrl>) {
        drainingRelays = relays - newRelays
        relays = newRelays
        manager.relayList = newRelays
        subscription.refresh()
        onRelaysSwitched?.invoke(newRelays)
        if (drainingRelays.isNotEmpty()) {
            scope.launch {
                delay(manager.timeout + DRAIN_GRACE_MS)
                drainingRelays = emptySet()
                subscription.refresh()
            }
        }
    }

    /**
     * NIP-46 `logout`: tells the signer this client is done, so it can drop the session. A
     * courtesy only: the caller deletes the transport key whether or not this is answered.
     */
    suspend fun logout() {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = { BunkerRequestLogout() },
                parser = LogoutResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<LogoutResult>) return

        throw convertExceptions("Could not log out", result)
    }

    suspend fun connect() {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestConnect(
                        remoteKey = remotePubkey,
                        permissions = permissions,
                        secret = secret,
                        clientMetadata = clientMetadata,
                    )
                },
                parser = ConnectResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<ConnectResult>) {
            return
        }

        throw convertExceptions("Could not connect", result)
    }

    suspend fun getPublicKey(): HexKey {
        val result =
            manager.launchWaitAndParse(
                bunkerRequestBuilder = {
                    BunkerRequestGetPublicKey()
                },
                parser = PubKeyResponse::parse,
            )

        if (result is SignerResult.RequestAddressed.Successful<PublicKeyResult>) {
            // Cache it so `pubKey` reflects the real identity from here on (self-encryption etc.).
            resolvedUserPubkey = result.result.pubkey
            return result.result.pubkey
        }

        throw convertExceptions("Could not get public key", result)
    }

    /**
     * NIP-46 has no private-zap command, but a private zap's payload is NIP-04-compatible, so the
     * recipient can open it with the bunker's `nip04_decrypt`. The sender's copy is keyed by a
     * hash of their raw private key, which a bunker never reveals, so that side can't be decrypted.
     */
    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent {
        if (event.zappedAuthor().firstOrNull() != pubKey) {
            throw SignerExceptions.CouldNotPerformException(
                "Remote (NIP-46) signers can only decrypt private zaps sent to this user",
            )
        }
        return PrivateZapRequestBuilder().decryptReceivedZapEvent(event, this)
    }

    /**
     * Key derivation needs the raw private key, and NIP-46 has no command for it.
     */
    override suspend fun deriveKey(nonce: HexKey): HexKey =
        throw SignerExceptions.UnsupportedMethodException(
            "Remote (NIP-46) signers do not support key derivation",
        )

    /**
     * NIP-BC `sign_psbt` over NIP-46. The bunker-side command is not yet
     * standardized/shipped, so this is intentionally unsupported until the
     * remote-signer ecosystem catches up.
     */
    override suspend fun signPsbt(psbtHex: String): String =
        throw SignerExceptions.UnsupportedMethodException(
            "Remote (NIP-46) signers do not support sign_psbt yet",
        )

    override fun hasForegroundSupport(): Boolean = true

    fun convertExceptions(
        title: String,
        result: SignerResult.RequestAddressed<*>,
    ): Exception =
        when (result) {
            is SignerResult.RequestAddressed.Successful<*> -> {
                IllegalStateException("$title: This should not happen. There is a bug on Quartz.")
            }

            is SignerResult.RequestAddressed.ReceivedButCouldNotParseEventFromResult<*> -> {
                IllegalStateException("$title: Failed to parse event: ${result.eventJson}.")
            }

            is SignerResult.RequestAddressed.ReceivedButCouldNotVerifyResultingEvent<*> -> {
                IllegalStateException("$title: Failed to verify event: ${result.invalidEvent.toJson()}.")
            }

            is SignerResult.RequestAddressed.ReceivedButCouldNotPerform<*> -> {
                SignerExceptions.CouldNotPerformException("$title: ${result.message}")
            }

            is SignerResult.RequestAddressed.Rejected<*> -> {
                SignerExceptions.ManuallyUnauthorizedException(
                    result.message?.takeIf { it.isNotBlank() }?.let { "$title: Remote signer returned an error: $it" }
                        ?: "$title: User has rejected the request.",
                )
            }

            is SignerResult.RequestAddressed.TimedOut<*> -> {
                SignerExceptions.TimedOutException("$title: User didn't accept or reject in time.")
            }
        }

    companion object {
        /** Past a request's own timeout, for an answer already on its way when the window closes. */
        private const val DRAIN_GRACE_MS = 5_000L

        fun fromBunkerUri(
            bunkerUri: String,
            signer: NostrSignerInternal,
            client: INostrClient,
            permissions: String? = null,
            clientMetadata: BunkerClientMetadata? = null,
            onAuthUrl: ((String) -> Unit)? = null,
            onAuthUrlSettled: ((String) -> Unit)? = null,
            onRelaysSwitched: ((Set<NormalizedRelayUrl>) -> Unit)? = null,
        ): NostrSignerRemote {
            if (!bunkerUri.startsWith(NostrConnectURI.BUNKER_SCHEME)) throw Exception("Invalid bunker uri")
            // Percent-decodes the values: signers built on the `url` crate (Opal, nak) send
            // `relay=wss%3A%2F%2F…`, which read raw is no relay at all.
            // No relay is not an error here: saved accounts load through this, and one that can't
            // sign beats one that can't load. A login checks for relays before it connects.
            val parsed = NostrConnectURI.parseBunker(bunkerUri) ?: throw Exception("Invalid pubkey in bunker uri")
            return NostrSignerRemote(
                signer = signer,
                remotePubkey = parsed.remoteSignerPubKey.lowercase(),
                relays = parsed.relays,
                client = client,
                permissions = permissions,
                secret = parsed.secret,
                clientMetadata = clientMetadata,
                onAuthUrl = onAuthUrl,
                onAuthUrlSettled = onAuthUrlSettled,
                onRelaysSwitched = onRelaysSwitched,
            )
        }
    }
}
