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
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fValue
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ioDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.concurrent.Volatile
import kotlin.coroutines.ContinuationInterceptor

/**
 * The client side of NIP-5F: one socket to the local signer, opened on the first request and
 * again after it drops, with responses matched to requests by id so many can be in flight.
 *
 * Nothing reads the socket while no request waits. A request made from [ioDispatcher] with
 * nobody else reading reads its own answer, on its own thread: no other thread has to wake up and
 * hand it over, which costs about as much as the socket round trip. Otherwise a reader on IO runs
 * until every waiting request has its answer; a caller on another dispatcher would only hop to IO
 * to wait and back, and that costs what the handoff does.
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
    ) {
        val writeLock = Mutex()

        /** Guards [pending] and [reading]. */
        val lock = Mutex()
        val pending = HashMap<String, CompletableDeferred<Nip5fResponse>>()

        /** Whether a request or the background reader is reading the socket. */
        var reading = false

        @Volatile var closed = false

        /** Runs the background reader; cancelled when the session closes. */
        val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    }

    private val sessionLock = Mutex()

    @Volatile
    private var session: Session? = null
    private var nextId = 0L

    /** The signer's hello on the current connection, or null when not connected. */
    val signerHello: Nip5fSignerHello? get() = session?.signer

    /** The current session, and whether it was just opened. */
    private suspend fun session(): Pair<Session, Boolean> =
        sessionLock.withLock {
            session?.takeIf { !it.closed }?.let { return it to false }
            open().also { session = it } to true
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
            return Session(connection, signerHello)
        } catch (e: Throwable) {
            connection.close()
            throw e
        }
    }

    /** Sends [method] with [params] and returns its result, or throws [Nip5fException]. */
    suspend fun request(
        method: String,
        params: List<Nip5fValue>,
    ): Nip5fValue {
        var (session, fresh) = session()
        val waiter = CompletableDeferred<Nip5fResponse>()
        var id = send(session, waiter, method, params)
        if (id == null) {
            // Nothing reads an idle socket, so a signer that went away is found by the first write
            // after it. That request never left, so it goes again on a new connection.
            if (fresh) throw SignerConnectionLostException(null)
            session = session().first
            id = send(session, waiter, method, params) ?: throw SignerConnectionLostException(null)
        }
        try {
            // Our own timeout is a failure of this request, not a cancellation: a caller's
            // withTimeout around this still cancels as usual.
            val response = withTimeoutOrNull(requestTimeoutMs) { awaitResponse(session, id, waiter) } ?: throw Nip5fTimeoutException("$method: the signer did not answer within $requestTimeoutMs ms")
            response.error?.let { throw Nip5fException(it) }
            return response.result ?: throw Nip5fException(Nip5fError.internal("empty result"))
        } finally {
            withContext(NonCancellable) { session.lock.withLock { session.pending.remove(id) } }
        }
    }

    /** Registers [waiter] and writes the request; null when the socket turned out to be closed. */
    private suspend fun send(
        session: Session,
        waiter: CompletableDeferred<Nip5fResponse>,
        method: String,
        params: List<Nip5fValue>,
    ): String? {
        val id =
            session.lock.withLock {
                if (session.closed) return null
                (++nextId).toString().also { session.pending[it] = waiter }
            }
        val line =
            try {
                Nip5fJson.write(Nip5fRequest(id, method, params))
            } catch (e: Exception) {
                withContext(NonCancellable) { session.lock.withLock { session.pending.remove(id) } }
                throw e
            }
        try {
            session.writeLock.withLock { session.connection.writeLine(line) }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { session.lock.withLock { session.pending.remove(id) } }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                session.lock.withLock { session.pending.remove(id) }
                closeSession(session, e)
            }
            return null
        }
        return id
    }

    /** Waits for [waiter]'s answer: reads it here when this is the right thread for it, see the class doc. */
    private suspend fun awaitResponse(
        session: Session,
        id: String,
        waiter: CompletableDeferred<Nip5fResponse>,
    ): Nip5fResponse {
        val readHere =
            session.lock.withLock {
                when {
                    waiter.isCompleted || session.reading -> {
                        false
                    }

                    currentCoroutineContext()[ContinuationInterceptor] === ioDispatcher -> {
                        session.reading = true
                        true
                    }

                    else -> {
                        startReader(session)
                        false
                    }
                }
            }
        if (readHere) readUntilAnswered(session, id, waiter)
        return waiter.await()
    }

    /** Starts the background reader. Call with [Session.lock] held and nobody reading. */
    private fun startReader(session: Session) {
        session.reading = true
        session.scope.launch {
            read(session) {
                // Under the lock: stops once nobody waits, so a request that comes after finds
                // nobody reading and starts a reader of its own.
                session.pending.isEmpty().also { if (it) session.reading = false }
            }
        }
    }

    /** Reads on this thread until [waiter] has its answer, then hands any others to the background reader. */
    private suspend fun readUntilAnswered(
        session: Session,
        id: String,
        waiter: CompletableDeferred<Nip5fResponse>,
    ) {
        try {
            read(session) { waiter.isCompleted }
        } finally {
            withContext(NonCancellable) {
                session.lock.withLock {
                    session.pending.remove(id)
                    session.reading = false
                    // Even after close(): the reader then finds the socket closed and fails the
                    // others, which would otherwise wait for a reader that never comes.
                    if (session.pending.isNotEmpty()) startReader(session)
                }
            }
        }
    }

    /**
     * Reads answers and hands each to its request until [done], checked with [Session.lock] held
     * after each one, says to stop. Closes the session when the socket ends or fails.
     */
    private suspend fun read(
        session: Session,
        done: () -> Boolean,
    ) {
        try {
            var handedOff = false
            while (true) {
                if (session.lock.withLock(action = done)) return
                if (handedOff && !session.connection.hasBufferedInput()) {
                    // About to block on the socket: let the requests just answered resume first.
                    // One on IO resumed from this thread waits in its queue, and another thread
                    // may only take it from there after about 100 us.
                    handedOff = false
                    yield()
                }
                val line = session.connection.readLine()
                if (line == null) {
                    closeSession(session, null)
                    return
                }
                // Off the socket now: it reaches its request even if this reader is cancelled, or
                // that request would wait for an answer already read. deliver() is cancelled, if
                // at all, before it takes the request out of pending, so it can just go again.
                // (Cheaper than withContext(NonCancellable) on every answer: 1.3 us and 545 bytes.)
                val delivered =
                    try {
                        deliver(session, line)
                    } catch (e: CancellationException) {
                        withContext(NonCancellable) { deliver(session, line) }
                        throw e
                    }
                if (delivered) handedOff = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            closeSession(session, e)
        }
    }

    /**
     * Hands [line]'s answer to its request; true when a request got it. Suspends only before the
     * request is taken out of pending, so a cancelled call can be made again with the same line.
     */
    private suspend fun deliver(
        session: Session,
        line: String,
    ): Boolean {
        val message = Nip5fJson.parse(line)
        // Lines without an id (and errors that matched no request) are not ours to handle.
        if (message !is Nip5fResponse || message.id == null) return false
        message.secret?.let {
            try {
                onSecret(it)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not store the NIP-5F client secret", e)
            }
        }
        val waiter = session.lock.withLock { session.pending.remove(message.id) } ?: return false
        waiter.complete(message)
        return true
    }

    private suspend fun closeSession(
        session: Session,
        cause: Throwable?,
    ) {
        val waiters =
            session.lock.withLock {
                session.closed = true
                session.reading = false
                session.pending.values
                    .toList()
                    .also { session.pending.clear() }
            }
        session.connection.close()
        val error = SignerConnectionLostException(cause)
        waiters.forEach { it.completeExceptionally(error) }
        session.scope.cancel()
    }

    /** For tests: nothing waits for an answer and nothing reads the socket. */
    @InternalQuartzApi
    suspend fun isIdle(): Boolean = session?.let { it.lock.withLock { it.pending.isEmpty() && !it.reading } } ?: true

    /** Whether the signer said it supports [method] on the current connection. */
    suspend fun supports(method: String): Boolean = method in session().first.signer.supportedMethods

    /**
     * Logs in: the signer always asks the user to pick an account, and returns its pubkey.
     *
     * Signers on the older draft (nips#1862, e.g. Amber desktop) read the first param of
     * `get_public_key` as an account and refuse the permissions array with error 3, so the
     * login is asked again without permissions.
     */
    suspend fun getPublicKey(permissions: List<Nip5fPermission> = emptyList()): HexKey {
        val params = if (permissions.isEmpty()) emptyList() else listOf(Nip5fValue.permissions(permissions))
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
            request(Nip5f.METHOD_PING, listOfNotNull(pubKey?.let(Nip5fValue::string))).asString() == "pong"
        } catch (e: Nip5fException) {
            if (e.code == Nip5fError.NOT_LOGGED_IN) false else throw e
        }

    /** Logs out of [pubKey]. */
    suspend fun disconnect(pubKey: HexKey): Boolean = request(Nip5f.METHOD_DISCONNECT, listOf(Nip5fValue.string(pubKey))).booleanOrNull() == true

    /** Signs the template as [pubKey]; the result is checked by the caller. */
    suspend fun signEvent(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
        pubKey: HexKey,
    ): Event {
        val result = request(Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fValue.template(createdAt, kind, tags, content), Nip5fValue.string(pubKey)))
        return result.eventOrNull() ?: throw Nip5fException(Nip5fError.internal("the signer returned an invalid event"))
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
    ): String = request(method, listOf(Nip5fValue.string(peer), Nip5fValue.string(text), Nip5fValue.string(pubKey))).asString()

    /**
     * Closes the socket: requests in flight fail with [SignerConnectionLostException], and the next
     * request opens a new one.
     */
    fun close() {
        // A request reading the socket sees it close and fails whatever was waiting.
        session?.let {
            it.closed = true
            it.connection.close()
        }
    }

    private fun Nip5fValue.asString(): String =
        stringOrNull()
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
