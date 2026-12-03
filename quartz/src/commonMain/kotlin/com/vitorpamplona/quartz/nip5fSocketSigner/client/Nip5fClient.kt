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
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fError
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fException
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fJson
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fResponse
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fSignerHello
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlin.concurrent.Volatile

/**
 * The client side of NIP-5F: one socket to the local signer, opened on the first request and
 * again after it drops, with responses matched to requests by id so many can be in flight.
 *
 * The signer may hand this client a `secret` beside a result; [onSecret] gets it, and must store
 * it where only the user can read it. [hello] is read on every (re)connect, so a new secret
 * goes out on the next one.
 *
 * Requests that ask the user can take minutes, so they wait up to [requestTimeoutMs].
 */
class Nip5fClient(
    private val connector: Nip5fConnector,
    private val hello: () -> Nip5fClientHello,
    private val onSecret: suspend (String) -> Unit = {},
    private val requestTimeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    private val helloTimeoutMs: Long = DEFAULT_HELLO_TIMEOUT_MS,
) {
    private class Session(
        val connection: Nip5fConnection,
        val signer: Nip5fSignerHello,
        val scope: CoroutineScope,
    ) {
        val writeLock = Mutex()
        val pending = HashMap<String, CompletableDeferred<Nip5fResponse>>()
        val pendingLock = Mutex()
        var closed = false
    }

    private val sessionLock = Mutex()

    @Volatile
    private var session: Session? = null
    private var nextId = 0L

    /** The signer's hello on the current connection, or null when not connected. */
    val signerHello: Nip5fSignerHello? get() = session?.signer

    private suspend fun session(): Session =
        sessionLock.withLock {
            session?.takeIf { !it.closed }?.let { return it }
            open().also { session = it }
        }

    private suspend fun open(): Session {
        val connection = connector.connect()
        try {
            val signerHello =
                withTimeoutOrNull(helloTimeoutMs) {
                    // The signer speaks first. Anything else is not a NIP-5F signer.
                    val line = connection.readLine() ?: throw Nip5fException(Nip5fError.internal("the signer closed the socket"))
                    Nip5fJson.parse(line) as? Nip5fSignerHello ?: throw Nip5fException(Nip5fError.internal("the socket did not greet as a NIP-5F signer"))
                } ?: throw Nip5fTimeoutException("the signer did not greet within $helloTimeoutMs ms")
            connection.writeLine(Nip5fJson.write(hello()))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = Session(connection, signerHello, scope)
            scope.launch { readLoop(session) }
            return session
        } catch (e: Throwable) {
            connection.close()
            throw e
        }
    }

    private suspend fun readLoop(session: Session) {
        var failure: Throwable? = null
        try {
            while (true) {
                val line = session.connection.readLine() ?: break
                val message = Nip5fJson.parse(line)
                // Lines without an id (and errors that matched no request) are not ours to handle.
                if (message !is Nip5fResponse || message.id == null) continue
                message.secret?.let {
                    try {
                        onSecret(it)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not store the NIP-5F client secret", e)
                    }
                }
                val waiter = session.pendingLock.withLock { session.pending.remove(message.id) }
                waiter?.complete(message)
            }
        } catch (e: CancellationException) {
            failure = e
        } catch (e: Exception) {
            failure = e
        } finally {
            closeSession(session, failure)
        }
    }

    private suspend fun closeSession(
        session: Session,
        cause: Throwable?,
    ) {
        val waiters =
            session.pendingLock.withLock {
                session.closed = true
                session.pending.values
                    .toList()
                    .also { session.pending.clear() }
            }
        session.connection.close()
        val error = SignerConnectionLostException(cause)
        waiters.forEach { it.completeExceptionally(error) }
        session.scope.cancel()
    }

    /** Sends [method] with [params] and returns its result, or throws [Nip5fException]. */
    suspend fun request(
        method: String,
        params: List<JsonElement>,
    ): JsonElement {
        val session = session()
        val waiter = CompletableDeferred<Nip5fResponse>()
        val id =
            session.pendingLock.withLock {
                if (session.closed) throw SignerConnectionLostException(null)
                (++nextId).toString().also { session.pending[it] = waiter }
            }
        try {
            session.writeLock.withLock {
                session.connection.writeLine(Nip5fJson.write(Nip5fRequest(id, method, JsonArray(params))))
            }
            // Our own timeout is a failure of this request, not a cancellation: a caller's
            // withTimeout around this still cancels as usual.
            val response = withTimeoutOrNull(requestTimeoutMs) { waiter.await() } ?: throw Nip5fTimeoutException("$method: the signer did not answer within $requestTimeoutMs ms")
            response.error?.let { throw Nip5fException(it) }
            return response.result ?: throw Nip5fException(Nip5fError.internal("empty result"))
        } finally {
            session.pendingLock.withLock { session.pending.remove(id) }
        }
    }

    /** Whether the signer said it supports [method] on the current connection. */
    suspend fun supports(method: String): Boolean = method in session().signer.supportedMethods

    /**
     * Logs in: the signer always asks the user to pick an account, and returns its pubkey.
     *
     * Signers on the older draft (nips#1862, e.g. Amber desktop) read the first param of
     * `get_public_key` as an account and refuse the permissions array with error 3, so the
     * login is asked again without permissions.
     */
    suspend fun getPublicKey(permissions: List<Nip5fPermission> = emptyList()): HexKey {
        val params = if (permissions.isEmpty()) emptyList() else listOf(Nip5fJson.permissions(permissions))
        val result =
            try {
                request(Nip5f.METHOD_GET_PUBLIC_KEY, params)
            } catch (e: Nip5fException) {
                if (e.code == Nip5fError.INVALID_PARAMS && params.isNotEmpty()) {
                    request(Nip5f.METHOD_GET_PUBLIC_KEY, emptyList())
                } else {
                    throw e
                }
            }.asString()
        if (!Nip5f.isPubKey(result)) throw Nip5fException(Nip5fError.internal("the signer returned an invalid pubkey"))
        return result
    }

    /** True when this client is logged in to [pubKey]; without one, whether the signer is up. */
    suspend fun ping(pubKey: HexKey? = null): Boolean =
        try {
            request(Nip5f.METHOD_PING, listOfNotNull(pubKey?.let(::JsonPrimitive))).asString() == "pong"
        } catch (e: Nip5fException) {
            if (e.code == Nip5fError.NOT_LOGGED_IN) false else throw e
        }

    /** Logs out of [pubKey]. */
    suspend fun disconnect(pubKey: HexKey): Boolean = (request(Nip5f.METHOD_DISCONNECT, listOf(JsonPrimitive(pubKey))) as? JsonPrimitive)?.booleanOrNull == true

    /** Signs the template as [pubKey]; the result is checked by the caller. */
    suspend fun signEvent(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
        pubKey: HexKey,
    ): Event {
        val result = request(Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fJson.template(createdAt, kind, tags, content), JsonPrimitive(pubKey)))
        return Nip5fJson.parseEvent(result) ?: throw Nip5fException(Nip5fError.internal("the signer returned an invalid event"))
    }

    suspend fun nip44Encrypt(
        peer: HexKey,
        plaintext: String,
        pubKey: HexKey,
    ): String = crypt(Nip5f.METHOD_NIP44_ENCRYPT, peer, plaintext, pubKey)

    suspend fun nip44Decrypt(
        peer: HexKey,
        ciphertext: String,
        pubKey: HexKey,
    ): String = crypt(Nip5f.METHOD_NIP44_DECRYPT, peer, ciphertext, pubKey)

    suspend fun nip04Encrypt(
        peer: HexKey,
        plaintext: String,
        pubKey: HexKey,
    ): String = crypt(Nip5f.METHOD_NIP04_ENCRYPT, peer, plaintext, pubKey)

    suspend fun nip04Decrypt(
        peer: HexKey,
        ciphertext: String,
        pubKey: HexKey,
    ): String = crypt(Nip5f.METHOD_NIP04_DECRYPT, peer, ciphertext, pubKey)

    private suspend fun crypt(
        method: String,
        peer: HexKey,
        text: String,
        pubKey: HexKey,
    ): String = request(method, listOf(JsonPrimitive(peer), JsonPrimitive(text), JsonPrimitive(pubKey))).asString()

    /**
     * Closes the socket: requests in flight fail with [SignerConnectionLostException], and the next
     * request opens a new one.
     */
    fun close() {
        // The read loop sees the socket close and fails whatever was waiting.
        session?.connection?.close()
    }

    private fun JsonElement.asString(): String =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw Nip5fException(Nip5fError.internal("expected a string result"))

    companion object {
        private const val TAG = "Nip5fClient"

        /** How long a request may wait for the user: the spec says they can take minutes. */
        const val DEFAULT_REQUEST_TIMEOUT_MS = 5 * 60 * 1000L

        /** How long the signer has to greet a new connection. */
        const val DEFAULT_HELLO_TIMEOUT_MS = 5_000L
    }
}

/**
 * The signer didn't greet a new connection, or didn't answer a request, in time. An ordinary
 * exception, not a cancellation, so callers can tell it apart from their own timeouts.
 */
class Nip5fTimeoutException(
    message: String,
) : Exception(message)

/** The socket to the signer closed while a request was waiting. */
class SignerConnectionLostException(
    cause: Throwable?,
) : Exception("The connection to the NIP-5F signer was lost", cause)
