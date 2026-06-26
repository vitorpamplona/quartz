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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Lightweight, query-only ElectrumX client for Namecoin name resolution.
 *
 * Connects over TCP/TLS to a Namecoin ElectrumX server and resolves
 * Namecoin names to their current values using the standard Electrum
 * protocol (scripthash-based lookups). Works with both the Namecoin
 * ElectrumX fork and stock ElectrumX pointed at a Namecoin node, as
 * long as the server has a name index.
 *
 * Resolution strategy:
 * 1. Build a canonical name index script for the identifier
 * 2. Compute the Electrum-style scripthash (reversed SHA-256)
 * 3. Query `blockchain.scripthash.get_history` to find the latest tx
 * 4. Fetch the raw transaction and parse the name value from the script
 *
 * Usage:
 * ```
 * val client = ElectrumxClient()
 * val result = client.nameShow("d/example", server)
 * ```
 */
class ElectrumXClient(
    private val connectTimeoutMs: Long = 10_000L,
    private val readTimeoutMs: Long = 15_000L,
    private val socketFactory: () -> SocketFactory = { SocketFactory.getDefault() },
    /**
     * How long [nameShowWithFallback] waits on one server before it also
     * starts the next one. A server that fails starts the next one at once.
     */
    private val hedgeDelayMs: Long = DEFAULT_HEDGE_DELAY_MS,
) : IElectrumXClient {
    @Deprecated("Kept for binary compatibility", level = DeprecationLevel.HIDDEN)
    constructor(
        connectTimeoutMs: Long = 10_000L,
        readTimeoutMs: Long = 15_000L,
        socketFactory: () -> SocketFactory = { SocketFactory.getDefault() },
    ) : this(connectTimeoutMs, readTimeoutMs, socketFactory, DEFAULT_HEDGE_DELAY_MS)

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    private val requestId = AtomicInteger(0)
    private val serverMutexes = ConcurrentHashMap<String, Mutex>()

    /**
     * Perform a name_show lookup against the given ElectrumX server.
     *
     * Uses the scripthash-based approach: computes the name's canonical
     * index script hash, queries transaction history, and parses the
     * name value from the latest transaction's output script.
     *
     * @param identifier Full Namecoin name, e.g. "d/example" or "id/alice"
     * @param server     ElectrumX server to query
     * @return [NameShowResult] on success, null if the name does not exist
     *         or the server is unreachable
     */
    suspend fun nameShow(
        identifier: String,
        server: ElectrumxServer,
    ): NameShowResult? =
        try {
            queryServer(identifier, server)
        } catch (e: CancellationException) {
            // Cancellation (e.g. this attempt lost the hedged race)
            // must propagate — never swallow it as a lookup failure.
            throw e
        } catch (e: NamecoinLookupException) {
            // Propagate name-not-found and expired — these are definitive answers.
            throw e
        } catch (e: Exception) {
            // Log but don't crash — callers handle null gracefully.
            logFailure(identifier, server, e)
            null
        }

    /**
     * One lookup on one server, one at a time per server. Unlike [nameShow]
     * it throws transport failures, so the race can report their cause.
     */
    private suspend fun queryServer(
        identifier: String,
        server: ElectrumxServer,
    ): NameShowResult? =
        withContext(Dispatchers.IO) {
            serverMutexes
                .getOrPut("${server.host}:${server.port}") { Mutex() }
                .withLock { connectAndQuery(identifier, server) }
        }

    private fun logFailure(
        identifier: String,
        server: ElectrumxServer,
        e: Exception,
    ) = Log.w("ElectrumXClient", "Failed to look up $identifier on ${server.host}:${server.port}", e)

    @Suppress("DEPRECATION")
    @Deprecated("Quartz no longer picks ElectrumX servers: pass one. Removed in 3.0.0.")
    suspend fun nameShow(identifier: String): NameShowResult? = nameShow(identifier, DEFAULT_ELECTRUMX_SERVERS.first())

    /**
     * Race the servers with staggered (hedged) starts until one gives a
     * definitive answer.
     *
     * The first server starts at once. Each next one starts when the one
     * before it fails, or after [hedgeDelayMs] if it is still running. A
     * found record wins at once. A negative answer (the name does not exist
     * or has expired) stops new attempts but waits up to [hedgeDelayMs] for
     * the ones already running, so a server that is behind on the chain, or
     * lying, cannot beat a slower server that holds the record. The other
     * attempts are then cancelled, and their sockets are closed, so a
     * stalled server costs [hedgeDelayMs] instead of its socket timeouts.
     *
     * @param identifier Full Namecoin name, e.g. "d/example"
     * @param servers    Servers in order of preference
     * @throws NamecoinLookupException.NameNotFound if the name definitively doesn't exist
     * @throws NamecoinLookupException.NameExpired if the name has expired
     * @throws NamecoinLookupException.ServersUnreachable if all servers failed with connection errors
     */
    override suspend fun nameShowWithFallback(
        identifier: String,
        servers: List<ElectrumxServer>,
    ): NameShowResult? =
        coroutineScope {
            if (servers.isEmpty()) {
                throw NamecoinLookupException.ServersUnreachable(
                    lastError = IllegalStateException("No ElectrumX servers configured"),
                    attempts = emptyList(),
                )
            }
            HedgedRace(this, identifier, servers).run()
        }

    /** State of one [nameShowWithFallback] call. Every field is guarded by [lock]. */
    private inner class HedgedRace(
        private val scope: CoroutineScope,
        private val identifier: String,
        private val servers: List<ElectrumxServer>,
    ) {
        private val answer = CompletableDeferred<NameShowResult>()

        // SupervisorJob: one attempt's failure must not cancel the others.
        private val raceJob = SupervisorJob(scope.coroutineContext[Job])
        private val raceScope = CoroutineScope(scope.coroutineContext + raceJob)
        private val lock = Any()
        private var nextIndex = 0
        private var running = 0
        private var negative: NamecoinLookupException? = null
        private var lastError: Exception? = null
        private val attempts = mutableListOf<ElectrumxServerAttempt>()

        suspend fun run(): NameShowResult {
            startNext()
            try {
                return answer.await()
            } finally {
                // The losers' sockets close on cancellation (see
                // connectAndQuery), so the caller's scope unwinds right away.
                raceJob.cancel()
            }
        }

        private fun startNext() {
            val server =
                synchronized(lock) {
                    if (negative != null || nextIndex >= servers.size) return
                    running++
                    servers[nextIndex++]
                }
            raceScope.launch { attempt(server) }
        }

        private suspend fun CoroutineScope.attempt(server: ElectrumxServer) {
            val hedge =
                launch {
                    delay(hedgeDelayMs)
                    startNext()
                }
            try {
                val result = queryServer(identifier, server)
                if (result != null) answer.complete(result) else failed(server, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NamecoinLookupException.NameNotFound) {
                negativeAnswer(e)
            } catch (e: NamecoinLookupException.NameExpired) {
                negativeAnswer(e)
            } catch (e: Exception) {
                logFailure(identifier, server, e)
                failed(server, e)
            } catch (e: Throwable) {
                // An Error must reach the caller, not the global exception
                // handler that SupervisorJob children report to.
                answer.completeExceptionally(e)
            } finally {
                hedge.cancel()
            }
        }

        private fun failed(
            server: ElectrumxServer,
            error: Exception?,
        ) {
            synchronized(lock) {
                running--
                if (error != null) lastError = error
                attempts +=
                    if (error == null) {
                        ElectrumxServerAttempt(
                            host = server.host,
                            port = server.port,
                            useSsl = server.useSsl,
                            category = ElectrumxFailureCategory.ProtocolError,
                            message = "Server returned no usable answer",
                        )
                    } else {
                        classifyAttempt(server, error)
                    }
            }
            startNext()
            settleIfDone()
        }

        private fun negativeAnswer(e: NamecoinLookupException) {
            val first =
                synchronized(lock) {
                    running--
                    (negative == null).also { if (it) negative = e }
                }
            if (first) {
                // Give the attempts already running a bounded chance to
                // produce the record.
                raceScope.launch {
                    delay(hedgeDelayMs)
                    answer.completeExceptionally(e)
                }
            }
            settleIfDone()
        }

        private fun settleIfDone() {
            val outcome =
                synchronized(lock) {
                    if (running > 0 || (negative == null && nextIndex < servers.size)) return
                    negative
                        ?: NamecoinLookupException.ServersUnreachable(
                            lastError = lastError,
                            attempts = attempts.toList(),
                        )
                }
            answer.completeExceptionally(outcome)
        }
    }

    private fun classifyAttempt(
        server: ElectrumxServer,
        e: Exception,
    ): ElectrumxServerAttempt {
        val (category, message) =
            when (e) {
                is ConnectException -> {
                    ElectrumxFailureCategory.ConnectionRefused to "Connection refused"
                }

                is SocketTimeoutException -> {
                    ElectrumxFailureCategory.Timeout to
                        "Connection timed out after ${connectTimeoutMs / 1000}s"
                }

                is UnknownHostException -> {
                    ElectrumxFailureCategory.DnsFailure to
                        "Server unreachable (DNS resolution failed)"
                }

                is SSLHandshakeException -> {
                    val msg = e.message.orEmpty()
                    val detail =
                        if (msg.contains("self-signed", ignoreCase = true) ||
                            msg.contains("anchor", ignoreCase = true)
                        ) {
                            "TLS handshake failed (self-signed certificate rejected)"
                        } else {
                            "TLS handshake failed: ${msg.take(100).ifBlank { "unknown error" }}"
                        }
                    ElectrumxFailureCategory.TlsHandshake to detail
                }

                is SSLException -> {
                    ElectrumxFailureCategory.TlsHandshake to
                        "TLS error: ${e.message?.take(100) ?: "unknown"}"
                }

                is IOException -> {
                    ElectrumxFailureCategory.IoError to
                        "I/O error: ${e.message?.take(100) ?: "unknown"}"
                }

                else -> {
                    ElectrumxFailureCategory.Unknown to
                        (e.message?.take(150) ?: e::class.simpleName ?: "Unknown error")
                }
            }
        return ElectrumxServerAttempt(
            host = server.host,
            port = server.port,
            useSsl = server.useSsl,
            category = category,
            message = message,
        )
    }

    /**
     * Test connectivity to a single ElectrumX server.
     *
     * Connects, negotiates protocol version, and optionally resolves a test
     * name. Returns detailed results including response time, TLS version,
     * and human-readable error messages.
     *
     * @param server     The server to test
     * @param testName   Optional name to resolve (e.g. "d/testls")
     * @return [ServerTestResult] with success/failure details
     */
    suspend fun testServer(
        server: ElectrumxServer,
        testName: String? = "d/testls",
    ): ServerTestResult =
        withContext(Dispatchers.IO) {
            val startTime = System.currentTimeMillis()
            try {
                val socket = createSocket(server)
                socket.soTimeout = readTimeoutMs.toInt()

                var tlsVersion: String? = null
                var serverCertPem: String? = null
                var certFingerprint: String? = null

                if (socket is javax.net.ssl.SSLSocket) {
                    // Force the handshake before touching the session: JSSE's
                    // getSession() can swallow a failed handshake and let the
                    // failure surface later as a generic I/O error, which would
                    // bypass the certificate-capture path below.
                    socket.startHandshake()
                    tlsVersion = socket.session.protocol
                    // Capture the server's leaf certificate for TOFU pinning
                    try {
                        val peerCerts = socket.session.peerCertificates
                        if (peerCerts.isNotEmpty() && peerCerts[0] is java.security.cert.X509Certificate) {
                            val x509 = peerCerts[0] as java.security.cert.X509Certificate
                            // PEM encode
                            val encoded =
                                java.util.Base64
                                    .getMimeEncoder(76, "\n".toByteArray())
                                    .encodeToString(x509.encoded)
                            serverCertPem = "-----BEGIN CERTIFICATE-----\n$encoded-----END CERTIFICATE-----"
                            // SHA-256 fingerprint
                            val digest = MessageDigest.getInstance("SHA-256").digest(x509.encoded)
                            certFingerprint = digest.joinToString(":") { "%02X".format(it) }
                        }
                    } catch (_: Exception) {
                        // Non-fatal — cert capture is best-effort
                    }
                }

                val writer = PrintWriter(socket.getOutputStream(), true)
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

                try {
                    // Negotiate protocol version
                    val versionReq =
                        buildRpcRequest(
                            "server.version",
                            listOf("AmethystNMC/0.1", PROTOCOL_VERSION),
                        )
                    writer.println(versionReq)
                    val versionResponse =
                        reader.readLine()
                            ?: return@withContext ServerTestResult(
                                server = server,
                                success = false,
                                responseTimeMs = System.currentTimeMillis() - startTime,
                                error = "Server returned empty response",
                                tlsVersion = tlsVersion,
                            )

                    // If a test name is provided, try to resolve it
                    if (testName != null) {
                        val nameScript =
                            buildNameIndexScript(testName.toByteArray(Charsets.US_ASCII))
                        val scriptHash = electrumScriptHash(nameScript)
                        val historyReq =
                            buildRpcRequest(
                                "blockchain.scripthash.get_history",
                                listOf(scriptHash),
                            )
                        writer.println(historyReq)
                        reader.readLine() // consume response
                    }

                    val elapsed = System.currentTimeMillis() - startTime
                    ServerTestResult(
                        server = server,
                        success = true,
                        responseTimeMs = elapsed,
                        tlsVersion = tlsVersion,
                        serverCertPem = serverCertPem,
                        certFingerprint = certFingerprint,
                    )
                } finally {
                    val _ = runCatching { writer.close() }
                    val _ = runCatching { reader.close() }
                    val _ = runCatching { socket.close() }
                }
            } catch (e: java.net.ConnectException) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = "Connection refused",
                )
            } catch (e: java.net.SocketTimeoutException) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = "Connection timed out after ${connectTimeoutMs / 1000}s",
                )
            } catch (e: java.net.UnknownHostException) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = "Server unreachable (DNS resolution failed)",
                )
            } catch (e: javax.net.ssl.SSLHandshakeException) {
                val detail =
                    if (e.message?.contains("self-signed", ignoreCase = true) == true ||
                        e.message?.contains("anchor", ignoreCase = true) == true
                    ) {
                        "TLS handshake failed (self-signed certificate rejected)"
                    } else {
                        "TLS handshake failed: ${e.message?.take(100) ?: "unknown error"}"
                    }
                // A rejected handshake means the session above never exposed
                // the peer's certificates — exactly the case the pin flow
                // exists for. Re-connect once with a capture-only trust
                // manager so the user can inspect and pin the certificate.
                val captured = if (server.useSsl) captureUntrustedPeerCert(server) else null
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = detail,
                    serverCertPem = captured?.pem,
                    certFingerprint = captured?.fingerprint,
                )
            } catch (e: javax.net.ssl.SSLException) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = "TLS error: ${e.message?.take(100) ?: "unknown"}",
                )
            } catch (e: java.io.IOException) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = "I/O error: ${e.message?.take(100) ?: "unknown"}",
                )
            } catch (e: Exception) {
                ServerTestResult(
                    server = server,
                    success = false,
                    responseTimeMs = System.currentTimeMillis() - startTime,
                    error = e.message?.take(150) ?: "Unknown error",
                )
            }
        }

    /** A peer's leaf certificate captured without validating it. */
    private class CapturedPeerCert(
        val pem: String,
        val fingerprint: String,
    )

    /**
     * Re-connects to [server] with a capture-only trust manager and returns
     * the leaf certificate it presents, or null when the second connection
     * fails too.
     *
     * Used by [testServer] after a rejected handshake so the user can inspect
     * and pin a certificate the trust store does not accept (a self-signed
     * server, a CA the device does not know). The capture connection goes
     * through the same [socketFactory] as a real connection — Tor included —
     * so the captured certificate is the one lookups would actually see,
     * sends nothing, and closes right after the handshake. Nothing becomes
     * trusted: accepting the certificate still takes the user's explicit pin.
     */
    private fun captureUntrustedPeerCert(server: ElectrumxServer): CapturedPeerCert? =
        runCatching {
            val captured = AtomicReference<java.security.cert.X509Certificate?>()
            val capturing =
                arrayOf<TrustManager>(
                    object : X509TrustManager {
                        override fun checkClientTrusted(
                            chain: Array<java.security.cert.X509Certificate>,
                            authType: String,
                        ) {}

                        override fun checkServerTrusted(
                            chain: Array<java.security.cert.X509Certificate>,
                            authType: String,
                        ) {
                            captured.set(chain.firstOrNull())
                        }

                        override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                    },
                )
            val ctx =
                try {
                    SSLContext.getInstance("TLSv1.2")
                } catch (_: Exception) {
                    SSLContext.getInstance("TLS")
                }
            ctx.init(null, capturing, SecureRandom())

            val baseSocket =
                socketFactory().createSocket().apply {
                    // Bounds the handshake reads, as in createSocket.
                    soTimeout = readTimeoutMs.toInt()
                    connect(InetSocketAddress(server.host, server.port), connectTimeoutMs.toInt())
                }
            val sslSocket = ctx.socketFactory.createSocket(baseSocket, server.host, server.port, true)
            try {
                (sslSocket as? javax.net.ssl.SSLSocket)?.let { ssl ->
                    val modern = ssl.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }
                    if (modern.isNotEmpty()) ssl.enabledProtocols = modern.toTypedArray()
                    ssl.soTimeout = readTimeoutMs.toInt()
                    ssl.startHandshake()
                }
                val leaf = captured.get() ?: return null
                val encoded =
                    java.util.Base64
                        .getMimeEncoder(76, "\n".toByteArray())
                        .encodeToString(leaf.encoded)
                val fingerprint =
                    MessageDigest
                        .getInstance("SHA-256")
                        .digest(leaf.encoded)
                        .joinToString(":") { "%02X".format(it) }
                CapturedPeerCert("-----BEGIN CERTIFICATE-----\n$encoded-----END CERTIFICATE-----", fingerprint)
            } finally {
                val _ = runCatching { sslSocket.close() }
            }
        }.getOrNull()

    // ── internals ──────────────────────────────────────────────────────

    private suspend fun connectAndQuery(
        identifier: String,
        server: ElectrumxServer,
    ): NameShowResult? =
        coroutineScope {
            // Blocking socket I/O (connect, TLS handshake, readLine) ignores
            // coroutine cancellation, so a watcher coroutine closes the active
            // socket as soon as this coroutine is cancelled. The close unblocks
            // the parked I/O with a SocketException within milliseconds instead
            // of waiting out the socket timeout. UNDISPATCHED enters the try
            // before this function moves on, so a cancellation that arrives
            // before the watcher was scheduled still runs the finally.
            val closer = SocketCloser()
            val watcher =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        closer.close()
                    }
                }
            try {
                // Callers run this on Dispatchers.IO: the watcher needs a
                // second thread to close the socket while this one is parked.
                queryOnSocket(identifier, server, closer)
            } catch (e: Exception) {
                // If cancellation caused this failure, surface the
                // CancellationException so structured concurrency unwinds cleanly.
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                // Cancelling the watcher also closes the socket on the normal
                // path. That is a no-op after queryOnSocket closed it, and it
                // closes the TCP socket when createSocket threw after connect.
                watcher.cancel()
            }
        }

    private fun queryOnSocket(
        identifier: String,
        server: ElectrumxServer,
        closer: SocketCloser,
    ): NameShowResult? {
        val socket = createSocket(server, closer)
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

        try {
            // 1. Negotiate protocol version
            val versionReq = buildRpcRequest("server.version", listOf("AmethystNMC/0.1", PROTOCOL_VERSION))
            writer.println(versionReq)
            reader.readLine() // consume version response

            // 2. Compute the canonical name index scripthash
            val nameScript = buildNameIndexScript(identifier.toByteArray(Charsets.US_ASCII))
            val scriptHash = electrumScriptHash(nameScript)

            // 3. Get transaction history for this name
            val historyReq = buildRpcRequest("blockchain.scripthash.get_history", listOf(scriptHash))
            writer.println(historyReq)
            val historyResponse = reader.readLine() ?: return null
            val historyEntries = parseHistoryResponse(historyResponse) ?: return null
            if (historyEntries.isEmpty()) throw NamecoinLookupException.NameNotFound(identifier)

            // 4. Get the latest transaction (last entry = most recent update)
            val latestEntry = historyEntries.last()
            val txHash = latestEntry.first
            val height = latestEntry.second

            val txReq = buildRpcRequest("blockchain.transaction.get", listOf(txHash, true))
            writer.println(txReq)
            val txResponse = reader.readLine() ?: return null

            // 5. Get current block height to check name expiry
            val headersReq = buildRpcRequest("blockchain.headers.subscribe", emptyList<String>())
            writer.println(headersReq)
            val headersResponse = reader.readLine()
            val currentHeight = parseBlockHeight(headersResponse)

            // 6. Check if the name has expired
            if (currentHeight != null && height > 0) {
                val blocksSinceUpdate = currentHeight - height
                if (blocksSinceUpdate >= NAME_EXPIRE_DEPTH) {
                    throw NamecoinLookupException.NameExpired(identifier)
                }
            }

            // 7. Parse the name value from the transaction
            val result = parseNameFromTransaction(identifier, txHash, height, txResponse)
            // Populate expiresIn if we know the current height
            return if (result != null && currentHeight != null && height > 0) {
                result.copy(expiresIn = NAME_EXPIRE_DEPTH - (currentHeight - height))
            } else {
                result
            }
        } finally {
            val _ = runCatching { writer.close() }
            val _ = runCatching { reader.close() }
            val _ = runCatching { socket.close() }
        }
    }

    /**
     * Build the canonical script used by ElectrumX to index Namecoin names.
     *
     * Format: OP_NAME_UPDATE <push(name)> <push(empty)> OP_2DROP OP_DROP OP_RETURN
     *
     * This matches the `build_name_index_script` method in the Namecoin
     * ElectrumX fork (electrumx/lib/coins.py).
     */
    private fun buildNameIndexScript(nameBytes: ByteArray): ByteArray {
        val result = mutableListOf<Byte>()
        result.add(OP_NAME_UPDATE)
        result.addAll(pushData(nameBytes).toList())
        result.addAll(pushData(byteArrayOf()).toList()) // empty value
        result.add(OP_2DROP)
        result.add(OP_DROP)
        result.add(OP_RETURN)
        return result.toByteArray()
    }

    /**
     * Bitcoin-style push data encoding.
     */
    private fun pushData(data: ByteArray): ByteArray {
        val len = data.size
        return when {
            len < 0x4c -> {
                byteArrayOf(len.toByte()) + data
            }

            len <= 0xff -> {
                byteArrayOf(OP_PUSHDATA1, len.toByte()) + data
            }

            else -> {
                val lenBytes = byteArrayOf((len and 0xff).toByte(), ((len shr 8) and 0xff).toByte())
                byteArrayOf(OP_PUSHDATA2) + lenBytes + data
            }
        }
    }

    /**
     * Electrum protocol scripthash: SHA-256 of the script, byte-reversed, hex-encoded.
     */
    private fun electrumScriptHash(script: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(script)
        return digest.reversedArray().toHexKey()
    }

    /**
     * Parse the block height from a `blockchain.headers.subscribe` response.
     *
     * Response format: {"result": {"height": 814300, "hex": "..."}, ...}
     */
    private fun parseBlockHeight(raw: String?): Int? {
        if (raw == null) return null
        return try {
            val envelope = json.parseToJsonElement(raw).jsonObject
            val result = envelope["result"]?.jsonObject ?: return null
            result["height"]?.jsonPrimitive?.int
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parse the history response into a list of (txHash, height) pairs.
     */
    private fun parseHistoryResponse(raw: String): List<Pair<String, Int>>? {
        val envelope = json.parseToJsonElement(raw).jsonObject
        val error = envelope["error"]
        if (error != null && error !is JsonNull) return null

        val result = envelope["result"]?.jsonArray ?: return null
        return result.mapNotNull { entry ->
            val obj = entry.jsonObject
            val txHash = obj["tx_hash"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val height = obj["height"]?.jsonPrimitive?.int ?: return@mapNotNull null
            txHash to height
        }
    }

    /**
     * Parse a Namecoin name and value from a verbose transaction response.
     *
     * Scans each output for a NAME_UPDATE (OP_3 = 0x53) or NAME_FIRSTUPDATE
     * (OP_2 = 0x52) script,
     * then extracts the name and value from the script's push data.
     */
    private fun parseNameFromTransaction(
        identifier: String,
        txHash: String,
        height: Int,
        raw: String,
    ): NameShowResult? {
        val envelope = json.parseToJsonElement(raw).jsonObject
        val error = envelope["error"]
        if (error != null && error !is JsonNull) return null

        val result = envelope["result"]?.jsonObject ?: return null
        val vouts = result["vout"]?.jsonArray ?: return null

        for (vout in vouts) {
            val scriptHex =
                vout.jsonObject["scriptPubKey"]
                    ?.jsonObject
                    ?.get("hex")
                    ?.jsonPrimitive
                    ?.content
                    ?: continue

            // NAME_UPDATE scripts start with OP_3 (0x53);
            // NAME_FIRSTUPDATE scripts start with OP_2 (0x52). Both carry the
            // current value at the time of that on-chain operation.
            if (!scriptHex.startsWith("53") && !scriptHex.startsWith("52")) continue

            val scriptBytes = hexToBytes(scriptHex)
            val parsed = parseNameScript(scriptBytes) ?: continue

            // Verify this is the name we're looking for
            if (parsed.first == identifier) {
                return NameShowResult(
                    name = parsed.first,
                    value = parsed.second,
                    txid = txHash,
                    height = height,
                )
            }
        }

        return null
    }

    /**
     * Parse a NAME_UPDATE script to extract the name and value.
     *
     * Script format: OP_NAME_UPDATE <push(name)> <push(value)> OP_2DROP OP_DROP <address_script>
     *
     * @return Pair of (name, value) as strings, or null if parsing fails
     */
    private fun parseNameScript(script: ByteArray): Pair<String, String>? {
        if (script.isEmpty()) return null
        val op = script[0]
        if (op != OP_NAME_UPDATE && op != OP_NAME_FIRSTUPDATE) return null

        var pos = 1

        // Read name
        val (nameBytes, newPos1) = readPushData(script, pos) ?: return null
        pos = newPos1

        // FIRSTUPDATE has an extra <rand> push between name and value; skip it.
        if (op == OP_NAME_FIRSTUPDATE) {
            val (_, newPos2) = readPushData(script, pos) ?: return null
            pos = newPos2
        }

        // Read value
        val (valueBytes, _) = readPushData(script, pos) ?: return null

        val name = String(nameBytes, Charsets.US_ASCII)
        val value = String(valueBytes, Charsets.UTF_8)
        return name to value
    }

    /**
     * Read a push-data encoded byte sequence from the script at the given position.
     *
     * @return Pair of (data, nextPosition), or null if the script is malformed
     */
    private fun readPushData(
        script: ByteArray,
        pos: Int,
    ): Pair<ByteArray, Int>? {
        if (pos >= script.size) return null

        val opcode = script[pos].toInt() and 0xff
        return when {
            opcode == 0 -> {
                // OP_0 / push empty
                byteArrayOf() to (pos + 1)
            }

            opcode < 0x4c -> {
                // Direct push: opcode is the length
                val end = pos + 1 + opcode
                if (end > script.size) return null
                script.copyOfRange(pos + 1, end) to end
            }

            opcode == 0x4c -> {
                // OP_PUSHDATA1: next byte is length
                if (pos + 2 > script.size) return null
                val len = script[pos + 1].toInt() and 0xff
                val end = pos + 2 + len
                if (end > script.size) return null
                script.copyOfRange(pos + 2, end) to end
            }

            opcode == 0x4d -> {
                // OP_PUSHDATA2: next 2 bytes are length (little-endian)
                if (pos + 3 > script.size) return null
                val len =
                    (script[pos + 1].toInt() and 0xff) or
                        ((script[pos + 2].toInt() and 0xff) shl 8)
                val end = pos + 3 + len
                if (end > script.size) return null
                script.copyOfRange(pos + 3, end) to end
            }

            else -> {
                null
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        for (i in 0 until len step 2) {
            data[i / 2] =
                (
                    (Character.digit(hex[i], 16) shl 4) +
                        Character.digit(hex[i + 1], 16)
                ).toByte()
        }
        return data
    }

    private fun createSocket(
        server: ElectrumxServer,
        closer: SocketCloser? = null,
    ): Socket {
        // Create the base socket through the injected factory, which
        // may route through a SOCKS proxy (e.g. Tor) if configured.
        val baseSocket =
            socketFactory().createSocket().apply {
                // Set the read timeout BEFORE connect(): the TLS handshake
                // below performs blocking reads, and layered SSLSocket reads
                // bottom out at this socket's streams, so this one timeout
                // bounds the handshake as well as later reads.
                soTimeout = readTimeoutMs.toInt()
                // Register the TCP socket before connect() so a cancelled
                // lookup can close it while the connect or the handshake is
                // parked. Closing the TCP socket, not the TLS one layered on
                // it, unblocks every read without waiting on TLS locks.
                closer?.register(this)
                connect(InetSocketAddress(server.host, server.port), connectTimeoutMs.toInt())
            }

        if (!server.useSsl) return baseSocket

        // Upgrade to TLS over the already-connected (possibly proxied) socket.
        // Pinned servers get a trust store of their own pins plus the system
        // CAs. A real trust store, instead of a no-op "trust-all"
        // X509TrustManager, is required because Samsung One UI 7 (Android 16)
        // and GrapheneOS reject connections that use the latter.
        val sslFactory = sslFactoryFor(server)
        val sslSocket: Socket
        try {
            sslSocket = sslFactory.createSocket(baseSocket, server.host, server.port, true)
        } catch (e: javax.net.ssl.SSLHandshakeException) {
            if (server.host.endsWith(".onion")) {
                // Pinned or system factory failed for .onion — fall back to trust-all.
                // This is safe: Tor provides E2E authentication via the onion
                // address, and the proxied socket bypasses Knox/GrapheneOS
                // trust-all rejection in practice.
                val fallbackSocket = onionSslFactory().createSocket(baseSocket, server.host, server.port, true)
                if (fallbackSocket is javax.net.ssl.SSLSocket) {
                    val supported = fallbackSocket.supportedProtocols
                    val modern = supported.filter { it == "TLSv1.2" || it == "TLSv1.3" }
                    if (modern.isNotEmpty()) {
                        fallbackSocket.enabledProtocols = modern.toTypedArray()
                    }
                }
                // Conscrypt's SSL sockets keep a read timeout of their own.
                fallbackSocket.soTimeout = readTimeoutMs.toInt()
                return fallbackSocket
            }
            throw e
        }

        // Enforce TLSv1.2+ — some OEM Conscrypt forks (Xiaomi MIUI, OnePlus ColorOS)
        // may negotiate TLS 1.0/1.1 by default for raw socket upgrades.
        if (sslSocket is javax.net.ssl.SSLSocket) {
            val supported = sslSocket.supportedProtocols
            val modern = supported.filter { it == "TLSv1.2" || it == "TLSv1.3" }
            if (modern.isNotEmpty()) {
                sslSocket.enabledProtocols = modern.toTypedArray()
            }
        }

        // Conscrypt's SSL sockets keep a read timeout of their own.
        sslSocket.soTimeout = readTimeoutMs.toInt()

        return sslSocket
    }

    /**
     * Fallback SSLSocketFactory for .onion addresses when the pinned
     * factory fails (e.g. cert rotated, unknown .onion server).
     *
     * Only used as a last resort after the factory from sslFactoryFor()
     * throws SSLHandshakeException. This is safe because:
     * 1. The connection is already end-to-end encrypted by Tor.
     * 2. The onion address IS the server's identity proof (public key hash).
     * 3. Proxied sockets via Tor SOCKS typically bypass OEM trust-all
     *    rejection (Samsung Knox, GrapheneOS hardened Conscrypt).
     *
     * Note: GrapheneOS or future Android versions may reject trust-all
     * TrustManagers even for proxied sockets. If this fallback stops
     * working, the .onion server's cert should be pinned in its
     * [ElectrumxServer.pinnedCertsPem].
     */
    private fun onionSslFactory(): SSLSocketFactory {
        val trustAll =
            arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(
                        chain: Array<java.security.cert.X509Certificate>,
                        authType: String,
                    ) {}

                    override fun checkServerTrusted(
                        chain: Array<java.security.cert.X509Certificate>,
                        authType: String,
                    ) {}

                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                },
            )
        val ctx =
            try {
                SSLContext.getInstance("TLSv1.2")
            } catch (_: Exception) {
                SSLContext.getInstance("TLS")
            }
        ctx.init(null, trustAll, SecureRandom())
        return ctx.socketFactory
    }

    /** Trust stores built from each server's own pins, keyed by those pins. */
    private val serverFactories = ConcurrentHashMap<List<String>, SSLSocketFactory>()

    /**
     * Picks the trust store for one server:
     * - its own [ElectrumxServer.pinnedCertsPem] plus the system CAs, when it has pins;
     * - the deprecated shared store, for `usePinnedTrustStore` and for unpinned
     *   `.onion` hosts (which always used it), until 3.0.0;
     * - the system and user-installed CAs otherwise.
     *
     * Every store includes the user-installed CAs (see [cachedDefaultSslFactory]).
     */
    @Suppress("DEPRECATION")
    private fun sslFactoryFor(server: ElectrumxServer): SSLSocketFactory =
        if (server.pinnedCertsPem.isNotEmpty()) {
            serverFactories.getOrPut(server.pinnedCertsPem) { buildPinnedSslFactory(server.pinnedCertsPem) }
        } else if (server.usePinnedTrustStore || server.host.endsWith(".onion")) {
            cachedLegacyPinnedSslFactory()
        } else {
            cachedDefaultSslFactory()
        }

    /** Lazy-cached default SSLSocketFactory. Thread-safe via volatile + DCL. */
    @Volatile
    private var defaultFactory: SSLSocketFactory? = null

    /**
     * The trust store for unpinned servers: the system CAs plus the
     * user-installed CAs of the device.
     *
     * Since Android 7 (API 24) an app's default trust decisions exclude the
     * user store, so [SSLSocketFactory.getDefault] rejects a server whose
     * certificate chains to a CA the user deliberately trusted on the device —
     * a self-hosted ElectrumX behind a home CA, or a StartOS server whose TLS
     * the StartOS root CA signs. Merging the user store here scopes that trust
     * to these ElectrumX connections instead of opting the whole app in
     * through its manifest. Off Android there is no separate user store and
     * this is the system store alone.
     */
    private fun cachedDefaultSslFactory(): SSLSocketFactory {
        defaultFactory?.let { return it }
        synchronized(this) {
            defaultFactory?.let { return it }
            return buildPinnedSslFactory(emptyList()).also { defaultFactory = it }
        }
    }

    /** User-supplied PEM certificates for the deprecated shared trust store. */
    private val dynamicCerts = mutableListOf<String>()

    /** Lazy-cached shared SSLSocketFactory. Thread-safe via volatile + DCL. */
    @Volatile
    private var legacyPinnedFactory: SSLSocketFactory? = null

    private fun cachedLegacyPinnedSslFactory(): SSLSocketFactory {
        legacyPinnedFactory?.let { return it }
        synchronized(this) {
            legacyPinnedFactory?.let { return it }
            return buildPinnedSslFactory(LEGACY_PINNED_CERTS + dynamicCerts).also { legacyPinnedFactory = it }
        }
    }

    /**
     * Add a PEM-encoded certificate to the shared trust store that servers
     * with `usePinnedTrustStore` use. Every certificate in it is accepted for
     * every such server.
     *
     * Invalidates the cached factory so the next connection picks it up.
     */
    @Deprecated(
        "Pin the certificate on its server instead: server.copy(pinnedCertsPem = listOf(pem)). Removed in 3.0.0.",
    )
    fun addPinnedCert(pem: String) {
        synchronized(this) {
            dynamicCerts.add(pem)
            legacyPinnedFactory = null // force rebuild
        }
    }

    /**
     * Replace all certificates added to the shared trust store.
     */
    @Deprecated(
        "Pin each certificate on its server instead, in ElectrumxServer.pinnedCertsPem. Removed in 3.0.0.",
    )
    fun setDynamicCerts(pems: List<String>) {
        synchronized(this) {
            dynamicCerts.clear()
            dynamicCerts.addAll(pems)
            legacyPinnedFactory = null
        }
    }

    /**
     * Build an SSLSocketFactory that trusts the given PEM certificates plus
     * the system CA store and the user-installed CA store.
     *
     * Previous versions used a "trust-all" TrustManager, but Samsung
     * devices running One UI 7 (Android 16) silently reject connections
     * that use a no-op X509TrustManager. Pinning the known self-signed
     * certs avoids this while maintaining security.
     *
     * Also handles OEM-specific quirks:
     * - Xiaomi MIUI/HyperOS: KeyStore.getDefaultType() may return unexpected
     *   types; we try the default first, then fall back to "PKCS12".
     * - OnePlus ColorOS: some versions require explicit TLSv1.2 protocol.
     * - All OEMs: SSLContext("TLSv1.2") is preferred over ("TLS") which may
     *   resolve to TLS 1.0 on older Conscrypt forks.
     */
    private fun buildPinnedSslFactory(pems: List<String>): SSLSocketFactory {
        val ks =
            try {
                KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            } catch (_: Exception) {
                // Fallback for Xiaomi devices where getDefaultType() returns an unsupported type
                KeyStore.getInstance("PKCS12").apply { load(null, null) }
            }

        val cf = CertificateFactory.getInstance("X.509")

        // Load the pinned certificates into the keystore
        for ((index, pem) in pems.withIndex()) {
            try {
                val cert = cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.US_ASCII)))
                ks.setCertificateEntry("electrumx_$index", cert)
            } catch (_: Exception) {
                // Skip malformed certs — the remaining ones may still work
            }
        }

        // Also load system CA certificates so that servers with real certs work too
        val systemTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        systemTmf.init(null as KeyStore?) // null = system default
        val systemTm = systemTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        if (systemTm != null) {
            for ((index, issuer) in systemTm.acceptedIssuers.withIndex()) {
                try {
                    ks.setCertificateEntry("system_$index", issuer)
                } catch (_: Exception) {
                    // Some OEMs return certs that can't be re-inserted; skip
                }
            }
        }

        // And the user-installed CAs of the device (see cachedDefaultSslFactory).
        loadUserInstalledCaCerts(ks)

        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(ks)

        // Prefer TLSv1.2 explicitly — SSLContext.getInstance("TLS") can resolve
        // to TLS 1.0 on some OEM Conscrypt forks (Xiaomi, OnePlus).
        val sslContext =
            try {
                SSLContext.getInstance("TLSv1.2")
            } catch (_: Exception) {
                SSLContext.getInstance("TLS")
            }
        sslContext.init(null, tmf.trustManagers, SecureRandom())
        return sslContext.socketFactory
    }

    /**
     * Adds every CA certificate from the Android user trust store to [ks].
     *
     * Since Android 7 (API 24) the platform excludes that store from an app's
     * default trust decisions; loading it here scopes the user's own trust
     * choices to these ElectrumX connections. A no-op where there is no
     * AndroidCAStore (desktop JVM) or the store cannot be read — the system
     * CAs the caller loaded still apply.
     */
    private fun loadUserInstalledCaCerts(ks: KeyStore) {
        val store =
            try {
                KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            } catch (_: Exception) {
                return
            }
        var index = 0
        val aliases = store.aliases() ?: return
        while (aliases.hasMoreElements()) {
            val alias = aliases.nextElement()
            if (!alias.startsWith("user:")) continue
            try {
                store.getCertificate(alias)?.let { ks.setCertificateEntry("user_ca_${index++}", it) }
            } catch (_: Exception) {
                // Skip entries that cannot be re-inserted; the rest may still work
            }
        }
    }

    /**
     * Closes a lookup's socket once the lookup is cancelled, including a
     * socket registered after the cancellation: [register] and [close] each
     * write their own field before reading the other's, so one of them
     * always sees both.
     */
    private class SocketCloser {
        private val socket = AtomicReference<Socket?>(null)

        @Volatile
        private var closed = false

        fun register(s: Socket) {
            socket.set(s)
            if (closed) {
                val _ = runCatching { s.close() }
            }
        }

        fun close() {
            closed = true
            val _ = socket.get()?.let { runCatching { it.close() } }
        }
    }

    companion object {
        /**
         * Default [hedgeDelayMs]. A healthy server answers a lookup in about
         * one to one and a half seconds, so most lookups open one connection.
         */
        const val DEFAULT_HEDGE_DELAY_MS = 1_500L

        private const val PROTOCOL_VERSION = "1.4"

        /**
         * Namecoin names expire this many blocks after their last update.
         * From chainparams.cpp: consensus.nNameExpirationDepth = 36000
         * (~250 days at ~10 min/block).
         */
        const val NAME_EXPIRE_DEPTH = 36_000

        // Namecoin script opcodes
        private const val OP_NAME_FIRSTUPDATE: Byte = 0x52 // OP_2 repurposed by Namecoin
        private const val OP_NAME_UPDATE: Byte = 0x53 // OP_3 repurposed by Namecoin
        private const val OP_2DROP: Byte = 0x6d
        private const val OP_DROP: Byte = 0x75
        private const val OP_RETURN: Byte = 0x6a
        private const val OP_PUSHDATA1: Byte = 0x4c
        private const val OP_PUSHDATA2: Byte = 0x4d

        /**
         * The shared trust store's built-in certificates, for servers that
         * still set the deprecated `usePinnedTrustStore`. Removed in 3.0.0.
         */
        private val LEGACY_PINNED_CERTS = listOf(NMC2_BITCOINS_SK_CERT_PEM, RELAY_TESTLS_BIT_CERT_PEM)
    }

    private fun buildRpcRequest(
        method: String,
        params: List<Any>,
    ): String {
        val id = requestId.incrementAndGet()
        val obj =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("method", method)
                put(
                    "params",
                    json.encodeToJsonElement(
                        ListSerializer(
                            JsonElement
                                .serializer(),
                        ),
                        params.map {
                            when (it) {
                                is Boolean -> JsonPrimitive(it)
                                is Number -> JsonPrimitive(it)
                                else -> JsonPrimitive(it.toString())
                            }
                        },
                    ),
                )
            }
        return json.encodeToString(JsonObject.serializer(), obj)
    }
}
