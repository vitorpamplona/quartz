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
package com.vitorpamplona.quartz.nip5fSocketSigner

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fTimeoutException
import com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket
import com.vitorpamplona.quartz.nip5fSocketSigner.client.SignerConnectionLostException
import com.vitorpamplona.quartz.nip5fSocketSigner.client.probe
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSession
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Nip5fSocketSignerTest {
    /** A host that signs for one key and lets the test decide what the user answers. */
    private class TestHost(
        val account: NostrSignerInternal,
    ) : Nip5fSignerHost {
        override val name = "test-signer"
        val knownClients = ConcurrentHashMap.newKeySet<String>()
        val logins = ConcurrentHashMap.newKeySet<Pair<String, HexKey>>()
        val loginRequests = mutableListOf<Nip5fLoginRequest>()

        @Volatile var approveLogin = true

        @Volatile var approveOps = true

        /** When set, a login waits on it, as if the user hadn't answered yet. */
        @Volatile var holdLogin: CompletableDeferred<Unit>? = null
        val loginCancelled = CompletableDeferred<Unit>()

        /** A locked signer: still logged in, but no key to sign with. */
        @Volatile var locked = false

        @Volatile var authorizeCalls = 0

        /** When set, every request waits on it before it is authorized. */
        @Volatile var holdSigns: CompletableDeferred<Unit>? = null

        /**
         * When set, authorizing holds its thread (like CPU work, which never suspends) until
         * this many requests are being authorized at once, or a few seconds pass.
         */
        @Volatile var meetInAuthorize: CountDownLatch? = null
        val metInAuthorize = ConcurrentHashMap.newKeySet<Boolean>()

        override suspend fun isKnownClient(clientId: String) = clientId in knownClients

        override suspend fun login(request: Nip5fLoginRequest): Nip5fLoginDecision {
            loginRequests.add(request)
            holdLogin?.let {
                try {
                    it.await()
                } catch (e: CancellationException) {
                    loginCancelled.complete(Unit)
                    throw e
                }
            }
            if (!approveLogin) return Nip5fLoginDecision.Declined()
            knownClients.add(request.client.id)
            logins.add(request.client.id to account.pubKey)
            return Nip5fLoginDecision.Approved(account.pubKey)
        }

        override suspend fun isLoggedIn(
            clientId: String,
            pubKey: HexKey,
        ) = (clientId to pubKey) in logins

        override suspend fun logout(
            clientId: String,
            pubKey: HexKey,
        ) {
            logins.remove(clientId to pubKey)
        }

        override suspend fun authorize(
            client: Nip5fCaller,
            pubKey: HexKey,
            operation: Nip5fOperation,
        ): Boolean {
            authorizeCalls++
            holdSigns?.await()
            meetInAuthorize?.let {
                it.countDown()
                metInAuthorize.add(it.await(5, TimeUnit.SECONDS))
            }
            return approveOps
        }

        override suspend fun signerFor(pubKey: HexKey): NostrSigner? = account.takeIf { it.pubKey == pubKey && !locked }
    }

    private lateinit var dir: Path
    private lateinit var path: Path
    private lateinit var scope: CoroutineScope
    private lateinit var host: TestHost
    private lateinit var server: Nip5fSignerServer

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("nip5f")
        path = dir.resolve("nostr").resolve("signer.sock")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        host = TestHost(NostrSignerInternal(KeyPair()))
        server = Nip5fSignerServer(UnixSocketListener.bind(path), host)
        server.start(scope)
    }

    @AfterTest
    fun tearDown() {
        server.stop()
        scope.cancel()
        dir.toFile().deleteRecursively()
    }

    private fun client(
        secret: () -> String? = { null },
        onSecret: suspend (String) -> Unit = {},
    ) = Nip5fClient(
        connector = UnixSocketConnector(path),
        hello = { Nip5fClientHello(client = "test", secret = secret()) },
        onSecret = onSecret,
        requestTimeoutMs = 10_000,
    )

    @Test
    fun socketIsPrivate() {
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path.parent)))
    }

    @Test
    fun logsInSignsEncryptsAndLogsOut() =
        runBlocking {
            withTimeout(20_000) {
                var stored: String? = null
                val client = client({ stored }) { stored = it }

                val pubKey = client.getPublicKey(listOf(Nip5fPermission("sign_event", 1)))
                assertEquals(host.account.pubKey, pubKey)
                assertEquals(listOf(Nip5fPermission("sign_event", 1)), host.loginRequests.single().permissions)
                assertTrue(
                    host.loginRequests
                        .single()
                        .client.isNew,
                )
                assertNotNull(stored, "a new client gets a secret with its first login")
                assertTrue(stored.length >= 32)
                assertEquals(
                    Nip5fSession.idOf(stored),
                    host.loginRequests
                        .single()
                        .client.id,
                )

                val signer = NostrSignerSocket(pubKey, client)
                val event = signer.sign<Event>(1700000000, 1, arrayOf(arrayOf("t", "nostr")), "hello")
                assertTrue(event.verify())
                assertEquals(pubKey, event.pubKey)
                assertEquals("hello", event.content)

                val peer = NostrSignerInternal(KeyPair())
                val cipher = signer.nip44Encrypt("secret message", peer.pubKey)
                assertEquals("secret message", peer.nip44Decrypt(cipher, pubKey))
                assertEquals("back", signer.nip44Decrypt(peer.nip44Encrypt("back", pubKey), peer.pubKey))
                assertEquals("old", signer.nip04Decrypt(peer.nip04Encrypt("old", pubKey), peer.pubKey))

                assertTrue(signer.isLoggedIn())
                assertTrue(signer.logout())
                assertFalse(signer.isLoggedIn())
                assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.sign<Event>(1, 1, emptyArray(), "") }
                client.close()
            }
        }

    @Test
    fun aKnownSecretIsTheSameClientAndKeepsItsLogins() =
        runBlocking {
            withTimeout(20_000) {
                var stored: String? = null
                val first = client({ stored }) { stored = it }
                val pubKey = first.getPublicKey()
                first.close()
                val secret = assertNotNull(stored)

                var secondGot: String? = null
                val second = client({ secret }) { secondGot = it }
                assertTrue(second.ping(pubKey), "the login survives a new connection")
                assertEquals(pubKey, second.getPublicKey())
                assertNull(secondGot, "a valid secret is never replaced")
                assertFalse(
                    host.loginRequests
                        .last()
                        .client.isNew,
                )

                val stranger = client({ "not-a-secret-this-signer-gave" })
                assertFalse(stranger.ping(pubKey))
                assertFailsWith<Nip5fException> { stranger.signEvent(1, 1, emptyArray(), "", pubKey) }.also { assertEquals(Nip5fError.NOT_LOGGED_IN, it.code) }
                second.close()
                stranger.close()
            }
        }

    @Test
    fun declinesKeepTheLogin() =
        runBlocking {
            withTimeout(20_000) {
                val client = client()
                host.approveLogin = false
                assertEquals(Nip5fError.DECLINED, assertFailsWith<Nip5fException> { client.getPublicKey() }.code)

                host.approveLogin = true
                val pubKey = client.getPublicKey()
                host.approveOps = false
                val signer = NostrSignerSocket(pubKey, client)
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { signer.sign<Event>(1, 1, emptyArray(), "") }
                assertTrue(client.ping(pubKey))
                client.close()
            }
        }

    @Test
    fun invalidCallsGetTheRightCodes() =
        runBlocking {
            withTimeout(20_000) {
                val client = client()
                val pubKey = client.getPublicKey()

                suspend fun code(
                    method: String,
                    vararg params: Nip5fValue,
                ) = assertFailsWith<Nip5fException> { client.request(method, params.toList()) }.code

                val str = { s: String -> Nip5fValue.string(s) }
                assertEquals(Nip5fError.METHOD_NOT_SUPPORTED, code("sign_psbt", str(pubKey)))
                assertEquals(Nip5fError.INVALID_PARAMS, code("ping", str(pubKey.uppercase())))
                assertEquals(Nip5fError.INVALID_PARAMS, code("disconnect"))
                assertEquals(Nip5fError.INVALID_PARAMS, code("sign_event", str("""{"kind":1,"content":"","tags":[],"created_at":1}"""), str(pubKey)))
                assertEquals(Nip5fError.INVALID_PARAMS, code("nip44_encrypt", str("npub1xyz"), str("x"), str(pubKey)))
                assertEquals(Nip5fError.NOT_LOGGED_IN, code("nip44_encrypt", str(pubKey), str("x"), str("b".repeat(64))))
                assertEquals("pong", client.request("ping", emptyList()).stringOrNull())
                client.close()
            }
        }

    @Test
    fun manyRequestsInFlightOnOneSocket() =
        runBlocking {
            withTimeout(20_000) {
                val client = client()
                val pubKey = client.getPublicKey()
                val signer = NostrSignerSocket(pubKey, client)
                val results =
                    (1..20)
                        .map { i -> async { signer.sign<Event>(1700000000L + i, 1, emptyArray(), "n$i") } }
                        .map { it.await() }
                assertEquals((1..20).map { "n$it" }, results.map { it.content })
                client.close()
            }
        }

    @Test
    fun noSignerIsSignerNotFound() =
        runBlocking {
            val missing = Nip5fClient(UnixSocketConnector(dir.resolve("none.sock")), { Nip5fClientHello() })
            assertFailsWith<SignerExceptions.SignerNotFoundException> { NostrSignerSocket("a".repeat(64), missing).nip44Encrypt("x", "b".repeat(64)) }
            Unit
        }

    @Test
    fun aSecondSignerDoesNotTakeOverTheSocket() {
        assertFailsWith<Nip5fSocketInUseException> { UnixSocketListener.bind(path) }
        assertTrue(UnixSocketConnection.isListening(path), "the first signer still serves")
    }

    @Test
    fun aSignerThatDoesNotUseTheLockIsStillRespected() {
        val other = dir.resolve("other.sock")
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { foreign ->
            foreign.bind(UnixDomainSocketAddress.of(other))
            assertFailsWith<Nip5fSocketInUseException> { UnixSocketListener.bind(other) }
        }
    }

    @Test
    fun aStaleSocketIsReplaced() {
        val stale = dir.resolve("stale.sock")
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { it.bind(UnixDomainSocketAddress.of(stale)) }
        assertTrue(Files.exists(stale), "a dead signer leaves its socket file behind")
        val listener = UnixSocketListener.bind(stale)
        assertTrue(UnixSocketConnection.isListening(stale))
        listener.close()
        assertFalse(Files.exists(stale))
    }

    /**
     * Signers on the closed draft (nips#1862, e.g. Amber desktop) read `get_public_key`'s param as an
     * account and answer a permission list with error 3. The login still works: without permissions.
     */
    @Test
    fun loginFallsBackForSignersOnTheOlderDraft() =
        runBlocking {
            withTimeout(20_000) {
                val oldPath = dir.resolve("old.sock")
                val account = KeyPair().pubKey.toHexKey()
                val seen = mutableListOf<String>()
                val listener = UnixSocketListener.bind(oldPath)
                val fake =
                    scope.async {
                        val connection = listener.accept()!!
                        connection.writeLine(Nip5fJson.write(Nip5fSignerHello("old", listOf("get_public_key", "sign_event", "ping"))))
                        while (true) {
                            val request = Nip5fJson.parse(connection.readLine() ?: break) as? Nip5fRequest ?: continue
                            seen.add(request.params.toString())
                            val response =
                                if (request.params.isEmpty()) {
                                    Nip5fResponse(request.id, Nip5fValue.string(account), null, secret = "ab".repeat(32))
                                } else {
                                    Nip5fResponse(request.id, null, Nip5fError.invalidParams("account must be a hex pubkey or npub"))
                                }
                            connection.writeLine(Nip5fJson.write(response))
                        }
                    }
                var saved: String? = null
                val client = Nip5fClient(UnixSocketConnector(oldPath), { Nip5fClientHello(client = "test") }, onSecret = { saved = it })
                assertEquals(account, client.getPublicKey(listOf(Nip5fPermission("sign_event", 1))))
                assertEquals(2, seen.size, "asked once with permissions, once without")
                assertEquals("[]", seen[1])
                assertEquals("ab".repeat(32), saved)
                client.close()
                listener.close()
                fake.cancel()
            }
        }

    @Test
    fun probeNamesTheSignerWithoutLoggingIn() =
        runBlocking {
            val hello = assertNotNull(UnixSocketConnector(path).probe())
            assertEquals("test-signer", hello.name)
            assertTrue(host.loginRequests.isEmpty(), "a probe asks the user nothing")
            assertTrue(host.knownClients.isEmpty())
        }

    @Test
    fun probeFindsNoSignerWhereNoneAnswers() =
        runBlocking {
            assertNull(UnixSocketConnector(dir.resolve("none.sock")).probe(), "no socket")

            val stale = dir.resolve("stale.sock")
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { it.bind(UnixDomainSocketAddress.of(stale)) }
            assertTrue(Files.exists(stale))
            assertNull(UnixSocketConnector(stale).probe(), "a socket file nobody listens on")

            val silent = dir.resolve("silent.sock")
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).use {
                it.bind(UnixDomainSocketAddress.of(silent))
                assertNull(UnixSocketConnector(silent).probe(timeoutMs = 300), "a listener that never greets")
            }
        }

    @Test
    fun aPromptEndsWhenItsClientHangsUp() =
        runBlocking {
            withTimeout(20_000) {
                host.holdLogin = CompletableDeferred()
                val client = client()
                val login = scope.async { runCatching { client.getPublicKey() } }
                while (host.loginRequests.isEmpty()) delay(20)
                client.close()
                host.loginCancelled.await()
                assertTrue(login.await().isFailure)
                assertTrue(host.logins.isEmpty(), "no login is recorded for a client that left")
            }
        }

    @Test
    fun theClientsOwnTimeoutIsAnErrorButTheCallersIsACancellation() =
        runBlocking {
            withTimeout(20_000) {
                val pubKey = client().getPublicKey()
                host.holdLogin = CompletableDeferred()
                val impatient = Nip5fClient(UnixSocketConnector(path), { Nip5fClientHello(client = "test") }, requestTimeoutMs = 200)
                assertFailsWith<Nip5fTimeoutException> { impatient.getPublicKey() }
                host.holdLogin = null

                // A signer that never answers a sign request.
                val slow = client()
                slow.getPublicKey()
                val signer = NostrSignerSocket(pubKey, slow)
                host.holdSigns = CompletableDeferred()
                assertNull(withTimeoutOrNull(300) { signer.sign<Event>(1L, 1, emptyArray(), "x") }, "the caller's timeout returns null")
                impatient.close()
                slow.close()
            }
        }

    @Test
    fun aWriteThePeerCannotTakeYetWaitsWithoutBlockingTheCallersThread() =
        runBlocking {
            val rawPath = dir.resolve("w.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val accepted = scope.async { listener.accept()!! }
            val writer = UnixSocketConnector(rawPath).connect()
            val reader = accepted.await()
            // Far more than a socket buffer holds, so most of it must wait for the reader.
            val line = "x".repeat(Nip5f.MAX_LINE_BYTES - 1)
            val single = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
            try {
                withTimeout(20_000) {
                    val write = launch(single) { writer.writeLine(line) }
                    // The same single thread still runs other work while that write waits.
                    assertEquals(42, withContext(single) { 42 })
                    assertTrue(write.isActive, "the write waits for the reader")
                    assertEquals(line, reader.readLine())
                    write.join()
                }
            } finally {
                single.close()
                writer.close()
                reader.close()
                listener.close()
            }
        }

    @Test
    fun requestsSentTogetherAreSignedInParallel() =
        runBlocking {
            val connection = UnixSocketConnector(path).connect()
            try {
                withTimeout(20_000) {
                    // Answers come in the order they finish, not the order they were asked.
                    val answers = HashMap<String, Nip5fResponse>()

                    suspend fun answerTo(id: String): Nip5fResponse {
                        while (id !in answers) {
                            val message = Nip5fJson.parse(assertNotNull(connection.readLine()))
                            if (message is Nip5fResponse && message.id != null) answers[message.id] = message
                        }
                        return answers.getValue(id)
                    }
                    connection.writeLine(Nip5fJson.write(Nip5fClientHello(client = "raw")))
                    connection.writeLine(Nip5fJson.write(Nip5fRequest("login", Nip5f.METHOD_GET_PUBLIC_KEY, emptyList())))
                    val pubKey = assertNotNull(answerTo("login").result?.stringOrNull())

                    host.meetInAuthorize = CountDownLatch(2)
                    val sign = { id: String -> Nip5fJson.write(Nip5fRequest(id, Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fValue.template(1L, 1, emptyArray(), id), Nip5fValue.string(pubKey)))) }
                    // Both in one write, so the session finds the second buffered behind the first.
                    connection.writeLine(sign("a") + "\n" + sign("b"))
                    assertNotNull(answerTo("a").result?.eventOrNull())
                    assertNotNull(answerTo("b").result?.eventOrNull())
                    assertEquals(setOf(true), host.metInAuthorize, "both requests were authorized at the same time")
                }
            } finally {
                connection.close()
            }
        }

    @Test
    fun aRequestThatStopsReadingHandsTheSocketToTheOthers() =
        runBlocking(Dispatchers.IO) {
            withTimeout(20_000) {
                val client = client()
                val pubKey = client.getPublicKey()
                host.holdSigns = CompletableDeferred()
                val calls = host.authorizeCalls
                // From IO with nobody reading: this request reads the socket itself.
                val reader = launch { client.signEvent(1L, 1, emptyArray(), "a", pubKey) }
                while (host.authorizeCalls < calls + 1) delay(10)
                val other = async { client.signEvent(1L, 1, emptyArray(), "b", pubKey) }
                while (host.authorizeCalls < calls + 2) delay(10)
                reader.cancelAndJoin()
                host.holdSigns!!.complete(Unit)
                assertEquals("b", withTimeout(5_000) { other.await() }.content, "someone else read the answer")
                client.close()
            }
        }

    @Test
    fun aSignerThatRestartsIsReachedAgain() =
        runBlocking {
            withTimeout(20_000) {
                val client = client()
                assertTrue(client.ping())
                server.stop()
                server.connections.first { it == 0 }
                server = Nip5fSignerServer(UnixSocketListener.bind(path), host)
                server.start(scope)
                // Nothing read the idle socket, so this request finds it closed when it writes, and
                // goes again on a new connection.
                assertTrue(client.ping(), "the first request after the restart reaches the new signer")
                client.close()
            }
        }

    @Test
    fun aReadCancelledHalfwayThroughALineKeepsWhatItRead() =
        runBlocking {
            val rawPath = dir.resolve("h.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val accepted = scope.async { listener.accept()!! }
            val writer = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(rawPath)) }
            val reader = accepted.await()
            try {
                withTimeout(10_000) {
                    writer.write(ByteBuffer.wrap("hello ".encodeToByteArray()))
                    // Takes "hello " and waits for the rest of the line, then is cancelled.
                    val waiting = launch { reader.readLine() }
                    delay(100)
                    waiting.cancelAndJoin()
                    writer.write(ByteBuffer.wrap("world\n".encodeToByteArray()))
                    assertEquals("hello world", reader.readLine())
                }
            } finally {
                writer.close()
                reader.close()
                listener.close()
            }
        }

    @Test
    fun aWriteCancelledHalfwayStillSendsTheWholeLine() =
        runBlocking {
            val rawPath = dir.resolve("w.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val accepted = scope.async { listener.accept()!! }
            val writer = UnixSocketConnector(rawPath).connect()
            val reader = accepted.await()
            try {
                withTimeout(10_000) {
                    // Larger than the socket's buffer, so most of it goes out after the first write.
                    val big = "x".repeat(900_000)
                    val lines = async(Dispatchers.IO) { listOf(reader.readLine(), reader.readLine()) }
                    launch {
                        // Already cancelled when it starts writing.
                        coroutineContext.job.cancel()
                        try {
                            writer.writeLine(big)
                        } catch (e: CancellationException) {
                            // expected
                        }
                    }.join()
                    writer.writeLine("next")
                    val (first, second) = lines.await()
                    assertEquals(big.length, first?.length, "the cancelled line went out whole")
                    assertEquals("next", second)
                }
            } finally {
                writer.close()
                reader.close()
                listener.close()
            }
        }

    @Test
    fun aSignerStoppedWhileClientsConnectLeavesNoneWaiting() =
        runBlocking {
            repeat(100) { i ->
                val socket = dir.resolve("stop$i.sock")
                val signer = Nip5fSignerServer(UnixSocketListener.bind(socket), host).also { it.start(scope) }
                val client = Nip5fClient(UnixSocketConnector(socket), { Nip5fClientHello(client = "test") }, helloTimeoutMs = 3_000)
                val ping = async(Dispatchers.IO) { runCatching { client.ping() } }
                // Stopped at a varying moment: before, while or after the signer accepts.
                repeat((i * 97) % 3_000) { Thread.onSpinWait() }
                signer.stop()
                val failure = withTimeout(10_000) { ping.await() }.exceptionOrNull()
                // Any answer, or a closed socket, is fine; waiting out the greeting is not.
                assertFalse(failure is Nip5fTimeoutException, "attempt $i: the signer left a connection open")
                client.close()
            }
        }

    /** A connection whose lines the test hands over one by one. */
    private class ScriptedConnection : Nip5fConnection {
        val toClient = Channel<String>(Channel.UNLIMITED)
        val fromClient = Channel<String>(Channel.UNLIMITED)
        val reading = Channel<Unit>(Channel.UNLIMITED)

        @Volatile var closed = false

        override suspend fun readLine(): String? {
            toClient.tryReceive().getOrNull()?.let { return it }
            if (closed) return null
            reading.send(Unit)
            return toClient.receive()
        }

        override suspend fun writeLine(line: String) {
            if (closed) throw IOException("closed")
            fromClient.send(line)
        }

        // Unlike a socket, does not wake a waiting read: the test answers it.
        override fun close() {
            closed = true
        }
    }

    @Test
    fun aClientClosedWhileAnAnswerArrivesFailsTheOtherRequests() =
        runBlocking {
            val connection = ScriptedConnection()
            connection.toClient.send(Nip5fJson.write(Nip5fSignerHello("scripted", Nip5f.REQUIRED_METHODS)))
            val client =
                Nip5fClient(
                    object : Nip5fConnector {
                        override suspend fun connect(): Nip5fConnection = connection
                    },
                    { Nip5fClientHello(client = "test") },
                )
            withTimeout(10_000) {
                // From IO with nobody reading: reads its own answer.
                val reads = async(Dispatchers.IO) { client.ping() }
                connection.fromClient.receive() // its hello
                val readsId = (Nip5fJson.parse(connection.fromClient.receive()) as Nip5fRequest).id
                connection.reading.receive()
                // From Default: waits for the first to hand the socket over.
                val waits = async(Dispatchers.Default) { runCatching { client.ping() } }
                connection.fromClient.receive()
                delay(100)
                // Closed just as the first one's answer arrives: the first gets it, and the other
                // must learn that the connection is gone instead of waiting for a reader.
                client.close()
                connection.toClient.send(Nip5fJson.write(Nip5fResponse(readsId, Nip5fValue.string("pong"), null)))
                assertTrue(reads.await())
                val failure = waits.await().exceptionOrNull()
                assertTrue(failure is SignerConnectionLostException, "got $failure")
            }
        }

    @Test
    fun readsCancelledAtAnyMomentLoseNoLine() =
        runBlocking {
            val rawPath = dir.resolve("l.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val accepted = scope.async { listener.accept()!! }
            val writer = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(rawPath)) }
            val reader = accepted.await()
            val lines = 2_000
            val writing =
                Thread {
                    for (i in 0 until lines) writer.write(ByteBuffer.wrap("$i\n".encodeToByteArray()))
                }.apply { start() }
            try {
                withTimeout(60_000) {
                    val got = ArrayList<String>()
                    var spin = 0
                    while (synchronized(got) { got.lastOrNull() } != "${lines - 1}") {
                        // Cancelled after a short and varying while: sometimes waiting for data,
                        // sometimes just as a line is taken out of the buffer.
                        val read = launch(Dispatchers.IO) { reader.readLine()?.let { synchronized(got) { got.add(it) } } }
                        repeat(spin++ % 2_000) { Thread.onSpinWait() }
                        read.cancelAndJoin()
                    }
                    assertEquals((0 until lines).map { it.toString() }, synchronized(got) { got.toList() })
                }
            } finally {
                writing.join()
                writer.close()
                reader.close()
                listener.close()
            }
        }

    @Test
    fun cancellingAReadLeavesTheConnectionOpen() =
        runBlocking {
            val rawPath = dir.resolve("r.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val accepted = scope.async { listener.accept()!! }
            val client = UnixSocketConnector(rawPath).connect()
            val server = accepted.await()
            try {
                withTimeout(10_000) {
                    val waiting = launch { server.readLine() }
                    delay(100)
                    waiting.cancelAndJoin()
                    client.writeLine("after")
                    assertEquals("after", server.readLine(), "the cancelled read did not close the socket")
                }
            } finally {
                client.close()
                server.close()
                listener.close()
            }
        }

    @Test
    fun bindLeavesAnExistingFolderAloneButTightensTheSpecFolder() {
        val shared = Files.createDirectories(dir.resolve("shared"))
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"))
        UnixSocketListener.bind(shared.resolve("s.sock")).close()
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(shared)))

        // The spec folder's full depth under macOS's per-user temp folder (/var/folders/…/T/) is past
        // the 104-byte socket path limit: build it under a short root instead.
        val home = Files.createTempDirectory(Path.of("/tmp"), "n5f")
        val spec = Files.createDirectories(home.resolve(".local").resolve("share").resolve("nostr"))
        Files.setPosixFilePermissions(spec, PosixFilePermissions.fromString("rwxr-xr-x"))
        UnixSocketListener.bind(spec.resolve("signer.sock")).close()
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(spec)))
        home.toFile().deleteRecursively()
    }

    @Test
    fun theServerReportsWhyItStoppedAccepting() =
        runBlocking {
            val broken =
                object : Nip5fListener {
                    override suspend fun accept(): Nip5fConnection = throw IOException("too many open files")

                    override fun close() {}
                }
            val stopped = CompletableDeferred<Exception?>()
            Nip5fSignerServer(broken, host).start(scope) { stopped.complete(it) }
            assertEquals("too many open files", withTimeout(5_000) { stopped.await() }?.message)

            val closed = CompletableDeferred<Exception?>()
            val fine =
                object : Nip5fListener {
                    override suspend fun accept(): Nip5fConnection? = null

                    override fun close() {}
                }
            Nip5fSignerServer(fine, host).start(scope) { closed.complete(it) }
            assertNull(withTimeout(5_000) { closed.await() }, "a listener that was closed is no failure")
        }

    @Test
    fun aLockedSignerAnswersTenWithoutAsking() =
        runBlocking {
            withTimeout(20_000) {
                val client = client()
                val pubKey = client.getPublicKey()
                host.locked = true
                val calls = host.authorizeCalls
                val e = assertFailsWith<Nip5fException> { client.signEvent(1L, 1, emptyArray(), "x", pubKey) }
                assertEquals(Nip5fError.INTERNAL, e.code)
                assertTrue(client.ping(pubKey), "the login stays")
                assertEquals(calls, host.authorizeCalls, "nobody is asked to approve what can't be signed")
                client.close()
            }
        }

    @Test
    fun aLineOverOneMebibyteIsRejected() =
        runBlocking {
            withTimeout(20_000) {
                val connection = UnixSocketConnection.open(path)
                assertTrue(Nip5fJson.parse(connection.readLine()!!) is Nip5fSignerHello)
                connection.writeLine("{\"id\":\"1\",\"method\":\"ping\",\"params\":[\"" + "a".repeat(Nip5f.MAX_LINE_BYTES) + "\"]}")
                val response = Nip5fJson.parse(connection.readLine()!!) as Nip5fResponse
                assertNull(response.id)
                assertEquals(Nip5fError.INVALID_REQUEST, response.error?.code)
                assertNull(connection.readLine(), "the signer hangs up")
                connection.close()
            }
        }
}
