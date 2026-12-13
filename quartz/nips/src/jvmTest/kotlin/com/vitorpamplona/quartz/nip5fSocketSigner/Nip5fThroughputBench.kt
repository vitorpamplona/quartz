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

import com.sun.management.ThreadMXBean
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.lang.management.ManagementFactory
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.util.concurrent.SynchronousQueue
import kotlin.concurrent.thread
import kotlin.test.Test

/**
 * NIP-5F throughput, run by hand: `NIP5F_BENCH=1 ./gradlew :quartz:jvmTest --tests "*Nip5fThroughputBench*" -i`.
 * Prints MB/s (request + response bytes on the wire) and bytes allocated per call.
 */
class Nip5fThroughputBench {
    private val enabled = System.getenv("NIP5F_BENCH") == "1"
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    private class OpenHost(
        val account: NostrSignerInternal,
    ) : Nip5fSignerHost {
        override val name = "bench"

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
        ) = true

        override suspend fun signerFor(pubKey: HexKey): NostrSigner? = account
    }

    private fun content(size: Int) = buildString(size) { repeat(size) { append(('a' + it % 26)) } }

    private fun tags(n: Int) = Array(n) { arrayOf("p", "f".repeat(64), "wss://relay.example.com", "mention") }

    private fun report(
        label: String,
        ops: Int,
        nanos: Long,
        bytes: Long,
        allocated: Long,
    ) {
        val secs = nanos / 1e9
        println(
            "NIP5F %-34s %8.1f MB/s %9.0f ops/s %10.1f us/op %12d B alloc/op %6.1fx alloc/wire"
                .format(label, bytes / secs / 1e6, ops / secs, nanos / 1e3 / ops, allocated / ops, allocated.toDouble() / bytes),
        )
    }

    private inline fun measure(
        label: String,
        bytesPerOp: Long,
        minMillis: Long,
        op: () -> Unit,
    ) {
        repeat(200) { op() }
        var ops = 0
        val t0 = System.nanoTime()
        val a0 = threads.currentThreadAllocatedBytes
        while (System.nanoTime() - t0 < minMillis * 1_000_000) {
            op()
            ops++
        }
        val a1 = threads.currentThreadAllocatedBytes
        report(label, ops, System.nanoTime() - t0, bytesPerOp * ops, a1 - a0)
    }

    @Test
    fun codec() {
        if (!enabled) return
        val signer = NostrSignerInternal(KeyPair())
        for ((size, nTags) in listOf(100 to 3, 10_000 to 20, 100_000 to 100, 900_000 to 200)) {
            val tags = tags(nTags)
            val text = content(size)
            val event = runBlocking { signer.sign<Event>(1_700_000_000, 1, tags, text) }
            val requestLine = Nip5fJson.write(Nip5fRequest("1", Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fValue.template(1_700_000_000, 1, tags, text), Nip5fValue.string(signer.pubKey))))
            val responseLine = Nip5fJson.write(Nip5fResponse("1", Nip5fValue.event(event), null))
            val wire = (requestLine.length + responseLine.length).toLong()
            measure("codec sign_event ${size / 1000}KB", wire, 2_000) {
                // client writes the request, server reads it and the template
                val req = Nip5fJson.parse(Nip5fJson.write(Nip5fRequest("1", Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fValue.template(1_700_000_000, 1, tags, text), Nip5fValue.string(signer.pubKey))))) as Nip5fRequest
                val _ = req.params[0].template().getOrThrow()
                // server writes the signed event, client reads it back into an Event
                val res = Nip5fJson.parse(Nip5fJson.write(Nip5fResponse(req.id, Nip5fValue.event(event), null))) as Nip5fResponse
                res.result!!.eventOrNull()!!
            }
        }
    }

    @Test
    fun socket() {
        if (!enabled) return
        val dir = Files.createTempDirectory("n5fb")
        val path = dir.resolve("s.sock")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val signer = NostrSignerInternal(KeyPair())
        val server = Nip5fSignerServer(UnixSocketListener.bind(path), OpenHost(signer))
        server.start(scope)
        val client = Nip5fClient(UnixSocketConnector(path), { Nip5fClientHello(client = "bench") })
        val peer = KeyPair().pubKey.toHexKey()
        try {
            runBlocking {
                val pubKey = client.getPublicKey()
                measure("socket ping", 60, 3_000) { runBlocking { client.ping(pubKey) } }
                // As an app calls it: from a coroutine on Dispatchers.Default, not a blocked thread.
                withContext(Dispatchers.Default) { measure("socket ping (caller on Default)", 60, 3_000) { client.ping(pubKey) } }
                withContext(Dispatchers.IO) { measure("socket ping (caller on IO)", 60, 3_000) { client.ping(pubKey) } }
                withContext(Dispatchers.Default) {
                    // 16 in flight at once on one socket.
                    measure("socket ping x16 concurrent", 16 * 60, 3_000) { (1..16).map { async { client.ping(pubKey) } }.awaitAll() }
                }
                // Does one socket sign in parallel? 16 small sign_events in flight against 16 in a row,
                // and the in-process floor for both.
                val small = tags(3)
                val note = content(100)
                withContext(Dispatchers.Default) {
                    measure("direct sign x16 sequential", 16, 3_000) { repeat(16) { signer.sign<Event>(1_700_000_000, 1, small, note) } }
                    measure("direct sign x16 parallel", 16, 3_000) { (1..16).map { async { signer.sign<Event>(1_700_000_000, 1, small, note) } }.awaitAll() }
                    measure("socket sign_event x16 sequential", 16, 3_000) { repeat(16) { client.signEvent(1_700_000_000, 1, small, note, pubKey) } }
                    measure("socket sign_event x16 concurrent", 16, 3_000) { (1..16).map { async { client.signEvent(1_700_000_000, 1, small, note, pubKey) } }.awaitAll() }
                }
                // As Amethyst calls it: from Dispatchers.IO.
                withContext(Dispatchers.IO) {
                    measure("socket ping x16 concurrent (IO)", 16 * 60, 3_000) { (1..16).map { async { client.ping(pubKey) } }.awaitAll() }
                    measure("socket sign_event x16 sequential (IO)", 16, 3_000) { repeat(16) { client.signEvent(1_700_000_000, 1, small, note, pubKey) } }
                    measure("socket sign_event x16 concurrent (IO)", 16, 3_000) { (1..16).map { async { client.signEvent(1_700_000_000, 1, small, note, pubKey) } }.awaitAll() }
                }
                for ((size, nTags) in listOf(100 to 3, 10_000 to 20, 100_000 to 100, 900_000 to 200)) {
                    val tags = tags(nTags)
                    val text = content(size)
                    val sample = client.signEvent(1_700_000_000, 1, tags, text, pubKey)
                    val wire = 2L * sample.toJson().length
                    // The floor: signing the same event in process, with no socket and no codec.
                    measure("direct sign ${size / 1000}KB", wire, 3_000) { runBlocking { signer.sign<Event>(1_700_000_000, 1, tags, text) } }
                    measure("socket sign_event ${size / 1000}KB", wire, 3_000) { runBlocking { client.signEvent(1_700_000_000, 1, tags, text, pubKey) } }
                }
                val plain = content(60_000)
                val cipher = client.nip44Encrypt(peer, plain, pubKey)
                measure("socket nip44_encrypt 60KB", (plain.length + cipher.length).toLong(), 3_000) { runBlocking { client.nip44Encrypt(peer, plain, pubKey) } }
            }
        } finally {
            client.close()
            server.stop()
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    /** Where one small sign_event's time goes, piece by piece, as an app calls it. */
    @Test
    fun breakdown() {
        if (!enabled) return
        val dir = Files.createTempDirectory("n5fk")
        val path = dir.resolve("s.sock")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val keys = KeyPair()
        val signer = NostrSignerInternal(keys)
        val server = Nip5fSignerServer(UnixSocketListener.bind(path), OpenHost(signer))
        server.start(scope)
        val client = Nip5fClient(UnixSocketConnector(path), { Nip5fClientHello(client = "bench") })
        val tags = tags(3)
        val note = content(100)
        try {
            runBlocking(Dispatchers.Default) {
                val pubKey = client.getPublicKey()
                val socketSigner = NostrSignerSocket(pubKey, client)
                val sample = signer.sign<Event>(1_700_000_000, 1, tags, note)
                val id = EventHasher.hashIdBytes(pubKey, 1_700_000_000, 1, tags, note)
                val privKey = keys.privKey!!
                val wire = Nip5fJson.write(Nip5fResponse("1", Nip5fValue.event(sample), null))
                measure("hash id", 1, 3_000) { EventHasher.hashIdBytes(pubKey, 1_700_000_000, 1, tags, note) }
                measure("schnorr sign", 1, 3_000) { Secp256k1Instance.signSchnorr(id, privKey, RandomInstance.bytes(32)) }
                measure("verify event", 1, 3_000) { sample.verify() }
                measure("signer.sign in process", 1, 3_000) { signer.sign<Event>(1_700_000_000, 1, tags, note) }
                measure("codec request+response", 1, 3_000) {
                    Nip5fJson.parse(Nip5fJson.write(Nip5fRequest("1", Nip5f.METHOD_SIGN_EVENT, listOf(Nip5fValue.template(1_700_000_000, 1, tags, note), Nip5fValue.string(pubKey)))))
                    (Nip5fJson.parse(wire) as Nip5fResponse).result!!.eventOrNull()
                }
                measure("socket ping", 1, 3_000) { client.ping(pubKey) }
                measure("socket client.signEvent", 1, 3_000) { client.signEvent(1_700_000_000, 1, tags, note, pubKey) }
                measure("socket NostrSignerSocket.sign", 1, 3_000) { socketSigner.sign<Event>(1_700_000_000, 1, tags, note) }
            }
        } finally {
            client.close()
            server.stop()
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    /** Where a round trip's time goes: raw sockets, then Quartz's transport, then the protocol. */
    @Test
    fun latency() {
        if (!enabled) return
        val dir = Files.createTempDirectory("n5fl")
        val line = """{"id":"1","method":"ping","params":[]}"""

        // 1. The floor: two threads, blocking channels, one small write and read each way.
        val rawPath = dir.resolve("raw.sock")
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply { bind(UnixDomainSocketAddress.of(rawPath)) }
        val echo =
            thread(isDaemon = true) {
                val c = server.accept()
                val buf = ByteBuffer.allocate(4096)
                while (true) {
                    buf.clear()
                    if (c.read(buf) < 0) break
                    buf.flip()
                    while (buf.hasRemaining()) c.write(buf)
                }
            }
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(rawPath))
            val out = (line + "\n").encodeToByteArray()
            val buf = ByteBuffer.allocate(4096)
            measure("raw socket echo", 2L * out.size, 3_000) {
                c.write(ByteBuffer.wrap(out))
                buf.clear()
                c.read(buf)
            }
        }
        server.close()
        echo.join(1000)

        // 2. Quartz's transport: readLine/writeLine on both ends, an echo coroutine as the signer.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val tPath = dir.resolve("t.sock")
        val listener = UnixSocketListener.bind(tPath)
        scope.launch {
            val c = listener.accept()!!
            while (true) c.writeLine(c.readLine() ?: break)
        }
        val conn = runBlocking { UnixSocketConnector(tPath).connect() }
        measure("transport echo (runBlocking per op)", 2L * line.length, 3_000) {
            runBlocking {
                conn.writeLine(line)
                conn.readLine()
            }
        }
        runBlocking(Dispatchers.Default) {
            measure("transport echo (caller on Default)", 2L * line.length, 3_000) {
                conn.writeLine(line)
                conn.readLine()
            }
        }
        conn.close()
        listener.close()
        scope.cancel()
        dir.toFile().deleteRecursively()
    }

    /**
     * Why a raw round trip costs what it does: the same small echo with one cost added at a time.
     * Each step runs on a fresh connected pair; the echo side is a plain thread.
     */
    @Test
    fun wakeups() {
        if (!enabled) return
        val dir = Files.createTempDirectory("n5fw")
        val out = """{"id":"1","method":"ping","params":[]}""".plus("\n").encodeToByteArray()
        var n = 0

        fun pair(): Pair<SocketChannel, SocketChannel> {
            val path = dir.resolve("p${n++}.sock")
            val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply { bind(UnixDomainSocketAddress.of(path)) }
            val a = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(path)) }
            val b = server.accept()
            server.close()
            return a to b
        }

        fun echoThread(
            b: SocketChannel,
            waitForInput: (SocketChannel) -> Unit,
        ) = thread(isDaemon = true) {
            val buf = ByteBuffer.allocate(4096)
            try {
                while (true) {
                    buf.clear()
                    var read = b.read(buf)
                    while (read == 0) {
                        waitForInput(b)
                        read = b.read(buf)
                    }
                    if (read < 0) break
                    buf.flip()
                    while (buf.hasRemaining()) b.write(buf)
                }
            } catch (e: IOException) {
                // closed
            }
        }

        fun readSome(
            a: SocketChannel,
            buf: ByteBuffer,
            waitForInput: (SocketChannel) -> Unit,
        ) {
            buf.clear()
            while (a.read(buf) == 0) waitForInput(a)
        }

        val spin: (SocketChannel) -> Unit = { Thread.onSpinWait() }

        fun selecting(): (SocketChannel) -> Unit {
            var selector: Selector? = null
            return { c ->
                val s =
                    selector ?: Selector.open().also {
                        c.register(it, SelectionKey.OP_READ)
                        selector = it
                    }
                s.select()
                s.selectedKeys().clear()
            }
        }

        val inA = ByteBuffer.allocate(4096)

        // 1. One thread drives both ends: the system calls and copies alone, no thread wakes up.
        pair().let { (a, b) ->
            val inB = ByteBuffer.allocate(4096)
            measure("1 thread, both ends", 2L * out.size, 3_000) {
                a.write(ByteBuffer.wrap(out))
                inB.clear()
                b.read(inB)
                inB.flip()
                b.write(inB)
                inA.clear()
                a.read(inA)
            }
            a.close()
            b.close()
        }

        // 2. Two threads, blocking reads: each direction wakes a sleeping thread.
        pair().let { (a, b) ->
            val t = echoThread(b) { }
            measure("2 threads, blocking", 2L * out.size, 3_000) {
                a.write(ByteBuffer.wrap(out))
                inA.clear()
                a.read(inA)
            }
            a.close()
            t.join(1000)
        }

        // 3. Two threads that never sleep: they spin on non-blocking reads, so nothing wakes up.
        pair().let { (a, b) ->
            a.configureBlocking(false)
            b.configureBlocking(false)
            val t = echoThread(b, spin)
            measure("2 threads, spinning", 2L * out.size, 3_000) {
                a.write(ByteBuffer.wrap(out))
                readSome(a, inA, spin)
            }
            a.close()
            t.join(1000)
        }

        // 4. Two threads that sleep in a Selector (epoll), as Quartz's transport does.
        pair().let { (a, b) ->
            a.configureBlocking(false)
            b.configureBlocking(false)
            val t = echoThread(b, selecting())
            val wait = selecting()
            measure("2 threads, Selector", 2L * out.size, 3_000) {
                a.write(ByteBuffer.wrap(out))
                readSome(a, inA, wait)
            }
            a.close()
            t.join(1000)
        }

        // 5. As 2, plus a reader thread that hands each reply to the caller: a third wake-up,
        // the shape of a client whose read loop and callers are different threads.
        pair().let { (a, b) ->
            val t = echoThread(b) { }
            val replies = SynchronousQueue<Int>()
            val reader =
                thread(isDaemon = true) {
                    val buf = ByteBuffer.allocate(4096)
                    try {
                        while (true) {
                            buf.clear()
                            val read = a.read(buf)
                            if (read < 0) break
                            replies.put(read)
                        }
                    } catch (e: IOException) {
                        // closed
                    } catch (e: InterruptedException) {
                        // stopped
                    }
                }
            measure("2 threads + handoff to caller", 2L * out.size, 3_000) {
                a.write(ByteBuffer.wrap(out))
                replies.take()
            }
            a.close()
            reader.interrupt()
            t.join(1000)
        }
        dir.toFile().deleteRecursively()
    }

    /** What the coroutine plumbing around each read and write costs on its own, with no I/O. */
    @Test
    fun dispatch() {
        if (!enabled) return
        runBlocking(Dispatchers.Default) {
            measure("withContext(IO) {} from Default", 1, 2_000) { withContext(Dispatchers.IO) { } }
            measure("runInterruptible(IO) {} from Default", 1, 2_000) { runInterruptible(Dispatchers.IO) { } }
            measure("launch+join on Default", 1, 2_000) { launch { }.join() }
            measure("CompletableDeferred handoff", 1, 2_000) {
                val d = CompletableDeferred<Unit>()
                launch(Dispatchers.IO) { d.complete(Unit) }
                d.await()
            }
            measure("withTimeoutOrNull(5 min) {}", 1, 2_000) { withTimeoutOrNull(300_000) { } }
            // What the client adds per answer, so a cancelled reader still delivers the line it read.
            measure("withContext(NonCancellable) {}", 1, 2_000) { withContext(NonCancellable) { } }
            val m = Mutex()
            measure("Mutex.withLock {}", 1, 2_000) { m.withLock { } }
        }
    }
}
