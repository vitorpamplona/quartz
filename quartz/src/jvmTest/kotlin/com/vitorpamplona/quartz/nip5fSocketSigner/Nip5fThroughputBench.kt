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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.nio.file.Files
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
                req.params[0].template().getOrThrow()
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
}
