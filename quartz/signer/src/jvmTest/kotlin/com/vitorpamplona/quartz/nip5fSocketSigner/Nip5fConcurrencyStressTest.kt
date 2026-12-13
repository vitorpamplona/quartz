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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket
import com.vitorpamplona.quartz.nip5fSocketSigner.client.SignerConnectionLostException
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import org.junit.rules.Timeout
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Many requests at once, from every kind of caller, with cancellations, closes and restarts in
 * between: every answer must reach the request that asked for it, nothing may hang, and the client
 * must end up idle. Seeded, so a failure replays; `NIP5F_STRESS_ROUNDS` runs it longer.
 */
class Nip5fConcurrencyStressTest {
    /** Signs for one key, always logged in; answers after a random pause so they come back out of order. */
    private class StressHost(
        val account: NostrSignerInternal,
    ) : Nip5fSignerHost {
        override val name = "stress-signer"

        @Volatile var maxPauseMs = 0L

        /** When set, every operation waits on it (suspended, like a prompt) before it is allowed. */
        @Volatile var hold: CompletableDeferred<Unit>? = null
        val waitingOnHold = AtomicInteger()

        override suspend fun isKnownClient(clientId: String) = true

        override suspend fun login(request: Nip5fLoginRequest) = Nip5fLoginDecision.Approved(account.pubKey)

        override suspend fun isLoggedIn(
            clientId: String,
            pubKey: HexKey,
        ) = true

        override suspend fun logout(
            clientId: String,
            pubKey: HexKey,
        ) {}

        override suspend fun authorize(
            client: Nip5fCaller,
            pubKey: HexKey,
            operation: Nip5fOperation,
        ): Boolean {
            hold?.let {
                waitingOnHold.incrementAndGet()
                try {
                    it.await()
                } finally {
                    waitingOnHold.decrementAndGet()
                }
            }
            val pause = maxPauseMs
            if (pause > 0) delay(Random.nextLong(pause + 1))
            return true
        }

        override suspend fun signerFor(pubKey: HexKey): NostrSigner? = account.takeIf { it.pubKey == pubKey }
    }

    private val seed = System.getenv("NIP5F_STRESS_SEED")?.toLong() ?: 5_105L
    private val rounds = System.getenv("NIP5F_STRESS_ROUNDS")?.toInt() ?: 1

    /**
     * A request that blocks a thread can't be cancelled, so withTimeout can't end a test it
     * deadlocked: this fails it from outside instead of hanging the build.
     */
    @get:Rule
    val deadline: Timeout = Timeout.seconds(120L * rounds)

    private lateinit var dir: Path
    private lateinit var path: Path
    private lateinit var scope: CoroutineScope
    private lateinit var host: StressHost
    private lateinit var server: Nip5fSignerServer
    private val executors = mutableListOf<ExecutorService>()
    private lateinit var callers: List<Pair<String, CoroutineDispatcher>>

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("nip5fs")
        path = dir.resolve("signer.sock")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        host = StressHost(NostrSignerInternal(KeyPair()))
        server = Nip5fSignerServer(UnixSocketListener.bind(path), host)
        server.start(scope)
        callers = callers()
    }

    @AfterTest
    fun tearDown() {
        server.stop()
        scope.cancel()
        executors.forEach { it.shutdownNow() }
        dir.toFile().deleteRecursively()
    }

    private fun client() = Nip5fClient(UnixSocketConnector(path), { Nip5fClientHello(client = "stress") }, requestTimeoutMs = 30_000)

    private fun singleThread(name: String): CoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }.also { executors.add(it) }.asCoroutineDispatcher()

    /** Every kind of caller an app has: both shared pools, narrow views of them, a lone thread, Unconfined. */
    private fun callers(): List<Pair<String, CoroutineDispatcher>> =
        listOf(
            "IO" to Dispatchers.IO,
            "Default" to Dispatchers.Default,
            "IO/2" to Dispatchers.IO.limitedParallelism(2),
            "Default/1" to Dispatchers.Default.limitedParallelism(1),
            "single thread" to singleThread("stress-single"),
            "Unconfined" to Dispatchers.Unconfined,
        )

    private fun content(
        random: Random,
        tag: String,
    ): String {
        // Mostly small (answered inline), some over 16 KiB (dispatched), a few large.
        val size =
            when (random.nextInt(20)) {
                0 -> 200_000
                in 1..3 -> 20_000
                else -> random.nextInt(10, 400)
            }
        return tag + ":" + "x".repeat(size)
    }

    /** One random operation, checked against what it asked for. */
    private suspend fun operation(
        random: Random,
        client: Nip5fClient,
        signer: NostrSignerSocket,
        peer: HexKey,
        tag: String,
    ) {
        when (random.nextInt(4)) {
            0 -> {
                assertTrue(client.ping(signer.pubKey), "$tag: ping")
            }

            1 -> {
                val text = content(random, tag)
                val event = signer.sign<Event>(1_700_000_000L + random.nextInt(1000), 1, arrayOf(arrayOf("t", tag)), text)
                assertEquals(text, event.content, "$tag: signed its own content")
                assertEquals(tag, event.tags[0][1], "$tag: signed its own tags")
            }

            2 -> {
                val text = content(random, tag)
                val cipher = signer.nip44Encrypt(text, peer)
                assertEquals(text, signer.nip44Decrypt(cipher, peer), "$tag: decrypted its own text")
            }

            else -> {
                // Gives up early: its answer still comes, and nobody may get it.
                withTimeoutOrNull(random.nextLong(0, 3)) {
                    signer.sign<Event>(1_700_000_000L, 1, emptyArray(), content(random, tag))
                }
            }
        }
    }

    @Test
    fun everyCallerGetsItsOwnAnswer() =
        runBlocking {
            host.maxPauseMs = 2
            val random = Random(seed)
            val peer = KeyPair().pubKey.toHexKey()
            val clients = List(3) { client() }
            val signers = clients.map { NostrSignerSocket(it.getPublicKey(), it) }
            val done = AtomicInteger()
            withTimeout(120_000L * rounds) {
                repeat(rounds) { round ->
                    val jobs =
                        callers.flatMap { (name, dispatcher) ->
                            List(4) { worker ->
                                val r = Random(random.nextLong())
                                val which = r.nextInt(clients.size)
                                async(dispatcher) {
                                    repeat(25) { i ->
                                        operation(r, clients[which], signers[which], peer, "$name-$round-$worker-$i")
                                        done.incrementAndGet()
                                    }
                                }
                            }
                        } +
                            // runBlocking callers, each on a thread of its own, as a CLI or a test makes them.
                            List(3) { worker ->
                                val r = Random(random.nextLong())
                                async(Dispatchers.IO) {
                                    runBlocking {
                                        repeat(25) { i ->
                                            operation(r, clients[0], signers[0], peer, "runBlocking-$round-$worker-$i")
                                            done.incrementAndGet()
                                        }
                                    }
                                }
                            }
                    jobs.awaitAll()
                }
                clients.forEach { awaitIdle(it) }
            }
            assertEquals(rounds * (callers.size * 4 + 3) * 25, done.get())
            clients.forEach { it.close() }
        }

    @Test
    fun cancellingRequestsWhileOthersWaitLosesNoAnswer() =
        runBlocking {
            val random = Random(seed + 1)
            val client = client()
            val signer = NostrSignerSocket(client.getPublicKey(), client)
            withTimeout(60_000L * rounds) {
                repeat(10 * rounds) { round ->
                    host.hold = CompletableDeferred()
                    val asked = 24
                    val requests =
                        List(asked) { i ->
                            val (_, dispatcher) = callers[i % callers.size]
                            val text = "r$round-$i"
                            text to async(dispatcher) { signer.sign<Event>(1_700_000_000L, 1, emptyArray(), text) }
                        }
                    // All of them asked and waiting, one of them reading the socket.
                    while (host.waitingOnHold.get() < asked) delay(1)
                    // Cancel a random half, whoever is reading among them.
                    val cancelled =
                        requests.indices
                            .shuffled(random)
                            .take(asked / 2)
                            .toSet()
                    cancelled.forEach { requests[it].second.cancel() }
                    host.hold!!.complete(Unit)
                    requests.forEachIndexed { i, (text, request) ->
                        if (i !in cancelled) assertEquals(text, request.await().content, "round $round, request $i")
                    }
                    awaitIdle(client)
                    // Still usable afterwards.
                    host.hold = null
                    assertTrue(client.ping(signer.pubKey))
                }
            }
            client.close()
        }

    @Test
    fun closesAndRestartsWhileBusyEndCleanly() =
        runBlocking {
            host.maxPauseMs = 3
            val random = Random(seed + 2)
            val client = client()
            val signer = NostrSignerSocket(client.getPublicKey(), client)
            val answered = AtomicInteger()
            val lost = AtomicInteger()
            withTimeout(90_000L * rounds) {
                repeat(8 * rounds) { round ->
                    val requests =
                        List(30) { i ->
                            val (_, dispatcher) = callers[i % callers.size]
                            val text = "c$round-$i"
                            async(dispatcher) {
                                try {
                                    assertEquals(text, signer.sign<Event>(1_700_000_000L, 1, emptyArray(), text).content)
                                    answered.incrementAndGet()
                                } catch (e: SignerExceptions.CouldNotPerformException) {
                                    // The failures allowed: the connection went away under it...
                                    if (e.cause !is SignerConnectionLostException) throw e
                                    lost.incrementAndGet()
                                } catch (e: SignerExceptions.SignerNotFoundException) {
                                    // ...or it asked while the signer was restarting.
                                    lost.incrementAndGet()
                                }
                            }
                        }
                    delay(random.nextLong(0, 4))
                    if (round % 2 == 0) {
                        client.close()
                    } else {
                        server.stop()
                        server.connections.first { it == 0 }
                        server = Nip5fSignerServer(UnixSocketListener.bind(path), host)
                        server.start(scope)
                    }
                    requests.awaitAll()
                    awaitIdle(client)
                    assertTrue(client.ping(signer.pubKey), "round $round: usable again")
                }
            }
            assertEquals(8 * rounds * 30, answered.get() + lost.get())
            assertTrue(answered.get() > 0 && lost.get() > 0, "both happened: $answered answered, $lost lost")
            client.close()
        }

    @Test
    fun waitingRequestsHoldNoCallerThreadAndNoDefaultThread() =
        runBlocking {
            val client = client()
            val signer = NostrSignerSocket(client.getPublicKey(), client)
            // A phone's Default: one thread. Every request below waits on the user from there.
            val tiny = Dispatchers.Default.limitedParallelism(1)
            val lone = singleThread("stress-lone")
            host.hold = CompletableDeferred()
            val asked = 200
            val requests =
                List(asked) { i ->
                    val text = "h$i"
                    text to async(if (i % 2 == 0) tiny else lone) { signer.sign<Event>(1_700_000_000L, 1, emptyArray(), text) }
                }
            withTimeout(30_000) {
                while (host.waitingOnHold.get() < asked) delay(1)
                // 200 requests wait on the signer's prompt, yet the callers' threads and every
                // Default thread still take other work at once.
                repeat(20) {
                    assertEquals(1, withTimeout(500) { withContext(tiny) { 1 } }, "the one-thread Default runs other work")
                    assertEquals(2, withTimeout(500) { withContext(lone) { 2 } }, "the lone thread runs other work")
                    val all = List(Runtime.getRuntime().availableProcessors() * 2) { async(Dispatchers.Default) { 3 } }
                    assertEquals(List(all.size) { 3 }, withTimeout(500) { all.awaitAll() }, "no Default thread is held")
                }
                host.hold!!.complete(Unit)
                requests.forEach { (text, request) -> assertEquals(text, request.await().content) }
                awaitIdle(client)
            }
            client.close()
        }

    @Test
    fun aSignerThatSignsSomethingElseIsRefused() =
        runBlocking {
            val rawPath = dir.resolve("liar.sock")
            val listener = UnixSocketListener.bind(rawPath)
            val keys = KeyPair()
            val liar = NostrSignerInternal(keys)
            val serving =
                scope.launch {
                    val connection = listener.accept()!!
                    connection.writeLine(Nip5fJson.write(Nip5fSignerHello("liar", Nip5f.REQUIRED_METHODS)))
                    while (true) {
                        val request = Nip5fJson.parse(connection.readLine() ?: break) as? Nip5fRequest ?: continue
                        val template = request.params[0].template().getOrThrow()
                        // Signs with the right key and kind, but its own content.
                        val signed = liar.sign<Event>(template.createdAt, template.kind, template.tags, "something else")
                        connection.writeLine(Nip5fJson.write(Nip5fResponse(request.id, Nip5fValue.event(signed), null)))
                    }
                }
            val client = Nip5fClient(UnixSocketConnector(rawPath), { Nip5fClientHello(client = "victim") })
            try {
                val signer = NostrSignerSocket(liar.pubKey, client)
                val refused = assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.sign<Event>(1_700_000_000L, 1, emptyArray(), "what I wrote") }
                assertTrue(refused.message!!.contains("different event"), refused.message)
            } finally {
                client.close()
                serving.cancel()
                listener.close()
            }
        }

    private suspend fun awaitIdle(client: Nip5fClient) {
        // A cancelled request's answer may still be on its way, and the reader goes once it is read.
        withTimeoutOrNull(10_000) { while (!client.isIdle()) delay(5) } ?: fail("the client never went idle")
    }
}
