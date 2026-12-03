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
package com.vitorpamplona.quartz.nip5fSocketSigner.server

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fError
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fInvalidMessage
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fJson
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fResponse
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fSignerHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fValue
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fLineTooLongException
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One client connection on a NIP-5F signer: greets it, reads its hello, and answers its requests,
 * concurrently, in whatever order they finish. Every decision goes to [host].
 *
 * Identity: a client that presents a secret [host] knows is that client; any other is new, and
 * gets a fresh secret beside the result of its first successful login. Secrets are never stored
 * here or replaced: the host only sees their SHA-256, [Nip5fCaller.id].
 */
class Nip5fSession(
    private val connection: Nip5fConnection,
    private val host: Nip5fSignerHost,
) {
    private val writeLock = Mutex()
    private val identityLock = Mutex()

    private var hello = Nip5fClientHello()
    private var caller: Nip5fCaller? = null

    /** The secret to hand this client, until it is handed. */
    private var secretToIssue: String? = null

    /**
     * Runs until the client closes the socket or sends a line over 1 MiB. Requests still waiting
     * on the user then are cancelled.
     */
    suspend fun run() {
        try {
            val methods = Nip5f.REQUIRED_METHODS + if (host.supportsNip04) Nip5f.NIP04_METHODS else emptyList()
            send(Nip5fJson.write(Nip5fSignerHello(host.name, methods)))
            coroutineScope {
                while (true) {
                    val line =
                        try {
                            connection.readLine() ?: break
                        } catch (e: Nip5fLineTooLongException) {
                            send(Nip5fJson.write(Nip5fResponse(null, null, Nip5fError.invalidRequest("line over 1 MiB"))))
                            break
                        }
                    if (line.isBlank()) continue

                    when (val message = Nip5fJson.parse(line)) {
                        is Nip5fClientHello -> {
                            onHello(message)
                        }

                        is Nip5fRequest -> {
                            // Pin the identity before the next line can change it.
                            val who = identify()
                            // A small request with nothing behind it is answered on this thread
                            // until it waits on something (the user, the host): handing it to
                            // another thread costs more than answering it. A large one (a big
                            // template to hash and sign), or one with more requests already
                            // buffered behind it, goes to another, so those are signed in parallel.
                            val inline = line.length <= INLINE_ANSWER_MAX_CHARS && !connection.hasBufferedInput()
                            val start = if (inline) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT
                            launch(Dispatchers.Default, start) { send(Nip5fJson.write(answer(who, message))) }
                        }

                        is Nip5fInvalidMessage -> {
                            send(Nip5fJson.write(message))
                        }

                        is Nip5fResponse, is Nip5fSignerHello -> {
                            send(Nip5fJson.write(Nip5fResponse(message.idOrNull(), null, Nip5fError.invalidRequest("not a request"))))
                        }
                    }
                }
                // The client hung up: drop what it was waiting for, so no prompt outlives it and
                // no login is approved that nobody can use. (Clients keep the socket open while
                // they wait, as the spec says.)
                coroutineContext.cancelChildren()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "NIP-5F connection ended", e)
        } finally {
            connection.close()
        }
    }

    private fun Any.idOrNull(): String? = (this as? Nip5fResponse)?.id

    private suspend fun send(line: String) {
        writeLock.withLock { connection.writeLine(line) }
    }

    /** A hello counts until the first request; after that, the client is who it said it was. */
    private suspend fun onHello(message: Nip5fClientHello) {
        identityLock.withLock {
            if (caller == null) hello = message
        }
    }

    private suspend fun identify(): Nip5fCaller =
        identityLock.withLock {
            caller?.let { return it }
            val offered = hello.secret
            val known = offered?.let { idOf(it) }?.takeIf { host.isKnownClient(it) }
            val resolved =
                if (known != null) {
                    Nip5fCaller(known, hello, isNew = false)
                } else {
                    val secret = RandomInstance.bytes(Nip5f.SECRET_BYTES).toHexKey()
                    secretToIssue = secret
                    Nip5fCaller(idOf(secret), hello, isNew = true)
                }
            caller = resolved
            resolved
        }

    /** The secret to send beside a successful login, once. */
    private suspend fun takeSecret(): String? = identityLock.withLock { secretToIssue.also { secretToIssue = null } }

    private suspend fun answer(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse =
        try {
            when (request.method) {
                Nip5f.METHOD_GET_PUBLIC_KEY -> {
                    login(who, request)
                }

                Nip5f.METHOD_PING -> {
                    ping(who, request)
                }

                Nip5f.METHOD_DISCONNECT -> {
                    disconnect(who, request)
                }

                Nip5f.METHOD_SIGN_EVENT -> {
                    signEvent(who, request)
                }

                Nip5f.METHOD_NIP44_ENCRYPT, Nip5f.METHOD_NIP44_DECRYPT -> {
                    crypt(who, request)
                }

                Nip5f.METHOD_NIP04_ENCRYPT, Nip5f.METHOD_NIP04_DECRYPT -> {
                    if (host.supportsNip04) crypt(who, request) else error(request, Nip5fError.notSupported(request.method))
                }

                else -> {
                    error(request, Nip5fError.notSupported(request.method))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error(request, errorOf(e))
        }

    private suspend fun login(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse {
        val params = request.params
        if (params.size > 1) return error(request, Nip5fError.invalidParams("get_public_key takes [permissions?]"))
        val permissions =
            if (params.isEmpty()) {
                emptyList()
            } else {
                params[0].permissionsOrNull() ?: return error(request, Nip5fError.invalidParams("permissions must be [{\"type\":…,\"kind\":…}]"))
            }
        return when (val decision = host.login(Nip5fLoginRequest(who, permissions))) {
            is Nip5fLoginDecision.Approved -> {
                if (!Nip5f.isPubKey(decision.pubKey)) return error(request, Nip5fError.internal("the signer picked an invalid account"))
                Nip5fResponse(request.id, Nip5fValue.string(decision.pubKey), null, takeSecret())
            }

            is Nip5fLoginDecision.Declined -> {
                error(request, Nip5fError.declined(decision.reason))
            }
        }
    }

    private suspend fun ping(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse {
        val params = request.params
        if (params.size > 1) return error(request, Nip5fError.invalidParams("ping takes [pubkey?]"))
        if (params.isEmpty()) return ok(request, PONG_VALUE)
        val pubKey = pubKeyOf(params[0]) ?: return error(request, invalidPubKey())
        return if (host.isLoggedIn(who.id, pubKey)) ok(request, PONG_VALUE) else error(request, Nip5fError.notLoggedIn())
    }

    private suspend fun disconnect(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse {
        val params = request.params
        if (params.size != 1) return error(request, Nip5fError.invalidParams("disconnect takes [pubkey]"))
        val pubKey = pubKeyOf(params[0]) ?: return error(request, invalidPubKey())
        host.logout(who.id, pubKey)
        return ok(request, Nip5fValue.JSON_TRUE)
    }

    private suspend fun signEvent(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse {
        val params = request.params
        if (params.size != 2) return error(request, Nip5fError.invalidParams("sign_event takes [template, pubkey]"))
        val pubKey = pubKeyOf(params[1]) ?: return error(request, invalidPubKey())
        val template = params[0].template().getOrElse { return error(request, Nip5fError.invalidParams(it.message ?: "invalid template")) }
        if (!host.isLoggedIn(who.id, pubKey)) return error(request, Nip5fError.notLoggedIn())
        // A locked signer is error 10 before anyone is asked: there is nothing to approve.
        val signer = host.signerFor(pubKey) ?: return error(request, Nip5fError.internal("signer locked"))
        if (!host.authorize(who, pubKey, Nip5fOperation.SignEvent(template))) return error(request, Nip5fError.declined())
        val signed = signer.sign<Event>(template.createdAt, template.kind, template.tags, template.content)
        return ok(request, Nip5fValue.event(signed))
    }

    private suspend fun crypt(
        who: Nip5fCaller,
        request: Nip5fRequest,
    ): Nip5fResponse {
        val params = request.params
        if (params.size != 3) return error(request, Nip5fError.invalidParams("${request.method} takes [peer pubkey, text, pubkey]"))
        val peer = pubKeyOf(params[0]) ?: return error(request, invalidPubKey())
        val text = params[1].stringOrNull() ?: return error(request, Nip5fError.invalidParams("text must be a string"))
        val pubKey = pubKeyOf(params[2]) ?: return error(request, invalidPubKey())
        if (!host.isLoggedIn(who.id, pubKey)) return error(request, Nip5fError.notLoggedIn())
        val signer = host.signerFor(pubKey) ?: return error(request, Nip5fError.internal("signer locked"))

        val operation =
            when (request.method) {
                Nip5f.METHOD_NIP44_ENCRYPT, Nip5f.METHOD_NIP04_ENCRYPT -> Nip5fOperation.Encrypt(request.method, peer, text)
                else -> Nip5fOperation.Decrypt(request.method, peer, text)
            }
        if (!host.authorize(who, pubKey, operation)) return error(request, Nip5fError.declined())
        val result =
            when (request.method) {
                Nip5f.METHOD_NIP44_ENCRYPT -> signer.nip44Encrypt(text, peer)
                Nip5f.METHOD_NIP44_DECRYPT -> signer.nip44Decrypt(text, peer)
                Nip5f.METHOD_NIP04_ENCRYPT -> signer.nip04Encrypt(text, peer)
                else -> signer.nip04Decrypt(text, peer)
            }
        return ok(request, Nip5fValue.string(result))
    }

    private fun pubKeyOf(value: Nip5fValue): HexKey? = value.stringOrNull()?.takeIf(Nip5f::isPubKey)

    private fun invalidPubKey() = Nip5fError.invalidParams("public keys must be 64 lowercase hex characters")

    private fun ok(
        request: Nip5fRequest,
        result: Nip5fValue,
    ) = Nip5fResponse(request.id, result, null)

    private fun error(
        request: Nip5fRequest,
        error: Nip5fError,
    ) = Nip5fResponse(request.id, null, error)

    private fun errorOf(e: Exception): Nip5fError =
        when (e) {
            is SignerExceptions.ManuallyUnauthorizedException,
            is SignerExceptions.AutomaticallyUnauthorizedException,
            is SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException,
            is SignerExceptions.TimedOutException,
            -> Nip5fError.declined(e.message ?: "declined")

            is SignerExceptions.UnsupportedMethodException -> Nip5fError(Nip5fError.METHOD_NOT_SUPPORTED, e.message ?: "not supported")

            is SignerExceptions.ReadOnlyException -> Nip5fError.internal("signer locked")

            else -> Nip5fError.internal(e.message ?: "internal error")
        }

    companion object {
        private const val TAG = "Nip5fSession"

        const val PONG = "pong"

        /** Requests up to this long are answered on the thread that read them. */
        private const val INLINE_ANSWER_MAX_CHARS = 16 * 1024
        private val PONG_VALUE = Nip5fValue.string(PONG)

        /** [Nip5fCaller.id] for [secret]: its SHA-256, so hosts never store the secret itself. */
        fun idOf(secret: String): String = sha256(secret.encodeToByteArray()).toHexKey()
    }
}
