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
package com.vitorpamplona.quartz.contextvm.mcp

import com.vitorpamplona.quartz.contextvm.cep04Encryption.CvmGiftWrap
import com.vitorpamplona.quartz.contextvm.cep04Encryption.EncryptionMode
import com.vitorpamplona.quartz.contextvm.cep22OversizedTransfer.OversizedTransferSender
import com.vitorpamplona.quartz.contextvm.cep41OpenStreams.OpenStreamFrame
import com.vitorpamplona.quartz.contextvm.core.CvmKinds
import com.vitorpamplona.quartz.contextvm.core.CvmMessageEvent
import com.vitorpamplona.quartz.contextvm.fixture.CvmFixtureServer
import com.vitorpamplona.quartz.contextvm.fixture.CvmRequest
import com.vitorpamplona.quartz.contextvm.fixture.InMemoryRelayPool
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcCodec
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcError
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcFailure
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcId
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcMessage
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcNotification
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcRequest
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcSuccess
import com.vitorpamplona.quartz.contextvm.transfer.ProgressEnvelope
import com.vitorpamplona.quartz.contextvm.transfer.ProgressToken
import com.vitorpamplona.quartz.contextvm.transport.CvmRelayPool
import com.vitorpamplona.quartz.contextvm.transport.CvmTransport
import com.vitorpamplona.quartz.contextvm.transport.DualSigner
import com.vitorpamplona.quartz.contextvm.transport.TimeoutMode
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The MCP client end to end, including both transfer profiles. */
class CvmMcpClientTest {
    private val relays = InMemoryRelayPool()
    private val serverSigner = NostrSignerInternal(KeyPair())
    private val clientSigner = NostrSignerInternal(KeyPair())
    private val plaintext = CvmGiftWrap(encryptionMode = EncryptionMode.DISABLED)

    private fun client() =
        CvmMcpClient(
            CvmTransport(
                relays = relays,
                signers = DualSigner(clientSigner, clientSigner),
                serverPubKey = serverSigner.pubKey,
                crypto = plaintext,
            ),
        )

    private fun fixture(handler: suspend (CvmRequest) -> JsonRpcMessage) =
        CvmFixtureServer(
            relays = relays,
            signer = serverSigner,
            crypto = plaintext,
            handler = handler,
        )

    /** The first request the client published (plaintext here), as the fixture would read it. */
    private fun firstRequest(): JsonRpcRequest = CvmMessageEvent.fromOrNull(relays.published.first { it.kind == CvmKinds.MESSAGE })!!.message() as JsonRpcRequest

    /** The progressToken the client derived for the first call it made: `call-<its JSON-RPC id>`. */
    private fun firstCallToken(): ProgressToken =
        ProgressToken.Text(
            firstRequest()
                .params!![McpParams.META]!!
                .jsonObject[McpParams.PROGRESS_TOKEN]!!
                .jsonPrimitive.content,
        )

    @Test
    fun `a second call on one client still correlates`() =
        runTest {
            // Every test here made exactly one call, so a server that answered
            // with a constant JSON-RPC id passed all of them -- and our own
            // fixture did precisely that until a two-call cordn test hung on it.
            // Ids advance per call and the client refuses a stale one, which is
            // correct and invisible until something makes the second call.
            val client = client()
            val fixture = fixture { request -> JsonRpcSuccess(request.id, buildJsonObject { put("ok", JsonPrimitive(true)) }) }
            fixture.start()

            val results =
                coroutineScope {
                    val pending =
                        async {
                            listOf(
                                client.callTool("first", timeoutMs = 5_000),
                                client.callTool("second", timeoutMs = 5_000),
                            )
                        }
                    while (!pending.isCompleted) {
                        yield()
                        fixture.pump()
                        yield()
                    }
                    pending.await()
                }

            assertEquals(2, results.size)
            results.forEach { assertFalse(it.isError) }
        }

    @Test
    fun `a stale response id is ignored rather than answering the wrong call`() =
        runTest {
            // The guard the test above depends on. A server pinned to the
            // first call's id answers it and nothing after it -- the request
            // must time out rather than accept an answer to a question we
            // already asked.
            val client = client()
            var pinned: JsonRpcId? = null
            val fixture =
                fixture { request ->
                    val id = pinned ?: request.id.also { pinned = it }
                    JsonRpcSuccess(id, buildJsonObject {})
                }
            fixture.start()

            coroutineScope {
                val first = async { client.callTool("first", timeoutMs = 5_000) }
                yield()
                fixture.pump()
                first.await()
            }

            val second =
                coroutineScope {
                    val pending = async { runCatching { client.callTool("second", timeoutMs = 200) } }
                    repeat(20) {
                        yield()
                        fixture.pump()
                        yield()
                    }
                    pending
                }
            assertTrue(second.await().isFailure, "a response carrying a stale id must not resolve the new call")
        }

    @Test
    fun `a tool call returns the server result`() =
        runTest {
            val fixture =
                fixture { request ->
                    JsonRpcSuccess(request.id, buildJsonObject { put("cursor", JsonPrimitive(7)) })
                }
            fixture.start()

            val result =
                coroutineScope {
                    val pending = async { client().callTool("msg_post", timeoutMs = 5_000) }
                    yield()
                    fixture.pump()
                    pending.await()
                }

            assertFalse(result.isError)
            assertEquals(
                7,
                result.result!!
                    .jsonObject["cursor"]!!
                    .jsonPrimitive.content
                    .toInt(),
            )
        }

    @Test
    fun `a tool call always carries a progressToken`() =
        runTest {
            // Without one a server MUST NOT start either transfer profile, so
            // omitting it would silently cap every response at one relay event.
            val fixture = fixture { request -> JsonRpcSuccess(request.id, buildJsonObject {}) }
            fixture.start()

            coroutineScope {
                val pending = async { client().callTool("x", timeoutMs = 5_000) }
                yield()
                fixture.pump()
                pending.await()
            }

            val meta = fixture.handledParams.first()!![McpParams.META]!!.jsonObject
            val id = (firstRequest().id as JsonRpcId.Num).value
            assertEquals("call-$id", meta[McpParams.PROGRESS_TOKEN]!!.jsonPrimitive.content)
        }

    @Test
    fun `an error response surfaces as an error rather than a throw`() =
        runTest {
            val fixture =
                fixture { request ->
                    JsonRpcFailure(
                        request.id,
                        JsonRpcError(JsonRpcError.PAYMENT_REQUIRED, "Payment Required"),
                    )
                }
            fixture.start()

            val result =
                coroutineScope {
                    val pending = async { client().callTool("priced", timeoutMs = 5_000) }
                    yield()
                    fixture.pump()
                    pending.await()
                }

            assertTrue(result.isError)
            assertEquals(JsonRpcError.PAYMENT_REQUIRED, result.error!!.code)
            assertNull(result.result)
        }

    @Test
    fun `a CEP-22 transfer reassembles into the effective response`() =
        runTest {
            val big = buildJsonObject { put("text", JsonPrimitive("x".repeat(400))) }
            val serialized = JsonRpcCodec.encode(JsonRpcSuccess(JsonRpcId.Num(0), big))

            // NO direct response, and that is the whole point: a chunked
            // response REPLACES the direct one. An earlier version of this test
            // had the fixture also answer normally, which meant the call was
            // ended by that answer and the reassembly only had to win a
            // tie-break. Against the reference coordinator, which sends frames
            // and nothing else, the same code hung until its deadline.
            val fixture = fixture { error("a chunked response is the only response") }
            fixture.start()

            val result =
                coroutineScope {
                    val pending = async { client().callTool("big", timeoutMs = 5_000) }
                    yield()

                    OversizedTransferSender(chunkChars = 64).frame(firstCallToken(), serialized).forEach { frame ->
                        fixture.reply(frame.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64))
                    }
                    pending.await()
                }

            assertEquals(
                "x".repeat(400),
                result.result!!
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
                "the reassembled payload is the response",
            )
        }

    @Test
    fun `a CEP-41 subscription ends on its budget instead of throwing`() =
        runTest {
            // The other half of the rule above, and the one that made every
            // live subscription an exception: if `close` does not complete the
            // request, an open-ended subscription has NO response to wait for,
            // so its budget running out is the only way it can end. Under
            // TimeoutMode.TOTAL that is a normal return, not a failure.
            val fixture = fixture { error("a subscription has no response to give") }
            fixture.start()

            val live = mutableListOf<String>()

            val result =
                coroutineScope {
                    val pending =
                        async {
                            client().callTool("sub", timeoutMs = 5_000, timeoutMode = TimeoutMode.TOTAL) { live += it }
                        }
                    yield()

                    listOf(
                        OpenStreamFrame.start(firstCallToken(), 1.0),
                        OpenStreamFrame.chunk(firstCallToken(), 2.0, 0, "pushed"),
                        OpenStreamFrame.close(firstCallToken(), 3.0, lastChunkIndex = 0),
                    ).forEach { frame ->
                        fixture.reply(frame.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64))
                    }

                    // No pump: nothing answers, and the budget is the exit.
                    pending.await()
                }

            assertEquals(listOf("pushed"), live, "fragments arrive as they are pushed")
            assertEquals(listOf("pushed"), result.streamed)
            assertNull(result.result, "there was no response, and that is not an error")
            assertFalse(result.isError)
        }

    @Test
    fun `a CEP-41 stream delivers fragments but close does not complete the call`() =
        runTest {
            // The rule worth pinning end to end: close says no more frames, and
            // the request is still only finished by its own JSON-RPC response.
            val fixture =
                fixture { request ->
                    JsonRpcSuccess(request.id, buildJsonObject { put("done", JsonPrimitive(true)) })
                }
            fixture.start()

            val live = mutableListOf<String>()

            val result =
                coroutineScope {
                    val pending =
                        async {
                            client().callTool("stream", timeoutMs = 5_000) { live += it }
                        }
                    yield()

                    listOf(
                        OpenStreamFrame.start(firstCallToken(), 1.0),
                        OpenStreamFrame.chunk(firstCallToken(), 2.0, 0, "Hello"),
                        OpenStreamFrame.chunk(firstCallToken(), 3.0, 1, " world"),
                        OpenStreamFrame.close(firstCallToken(), 4.0, lastChunkIndex = 1),
                    ).forEach { frame ->
                        fixture.reply(frame.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64))
                    }

                    // Only now does the request's own response arrive.
                    fixture.pump()
                    pending.await()
                }

            assertEquals(listOf("Hello", " world"), live)
            assertEquals(listOf("Hello", " world"), result.streamed)
            assertEquals(
                true,
                result.result!!
                    .jsonObject["done"]!!
                    .jsonPrimitive.content
                    .toBoolean(),
                "the call is completed by its JSON-RPC response, not by close",
            )
        }

    /** Every CEP-41 frame the client itself published for [token], in order. */
    private fun framesSentFor(token: ProgressToken): List<OpenStreamFrame> =
        relays.published
            .filter { it.kind == CvmKinds.MESSAGE && it.pubKey == clientSigner.pubKey }
            .mapNotNull { CvmMessageEvent.fromOrNull(it)?.message() as? JsonRpcNotification }
            .mapNotNull { ProgressEnvelope.parseOrNull(it) }
            .filter { it.token == token }
            .mapNotNull { OpenStreamFrame.parseOrNull(it) }

    @Test
    fun `a ping on an open stream is answered with a pong carrying its nonce`() =
        runTest {
            // CEP-41 keepalive: a server probes a quiet stream and fails it when the probe goes
            // unanswered. The reference coordinator (contextvm sdk: 30 s idle, 20 s probe) also
            // drops the whole client session then, which took every other call of ours that was
            // in flight on that key down with it: the lab's cordn coordinator logged a probe
            // timeout for every subscription Amethyst ever opened.
            val fixture = fixture { error("a subscription has no response to give") }
            fixture.start()

            coroutineScope {
                val pending = async { client().callTool("sub", timeoutMs = 5_000, timeoutMode = TimeoutMode.TOTAL) }
                yield()
                listOf(
                    OpenStreamFrame.start(firstCallToken(), 1.0),
                    OpenStreamFrame.ping(firstCallToken(), 2.0, nonce = "probe-1"),
                ).forEach { fixture.reply(it.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64)) }
                pending.await()
            }

            val pongs = framesSentFor(firstCallToken()).filterIsInstance<OpenStreamFrame.Pong>()
            assertEquals(listOf("probe-1"), pongs.map { it.nonce }, "the probe is answered, nonce and all")
        }

    @Test
    fun `a stream whose budget ran out is aborted so the server can let it go`() =
        runTest {
            // Without it the server kept the stream open after we stopped listening, so every
            // re-subscription left one more behind it, and that one's probe timeout is what
            // evicted the session.
            val fixture = fixture { error("a subscription has no response to give") }
            fixture.start()

            coroutineScope {
                val pending = async { client().callTool("sub", timeoutMs = 5_000, timeoutMode = TimeoutMode.TOTAL) }
                yield()
                fixture.reply(OpenStreamFrame.start(firstCallToken(), 1.0).envelope.toNotification(), clientSigner.pubKey, "0".repeat(64))
                pending.await()
            }

            val sent = framesSentFor(firstCallToken())
            assertTrue(sent.last() is OpenStreamFrame.Abort, "the stream we stopped reading is aborted: $sent")
        }

    @Test
    fun `a pong that never publishes does not hold the call past the abort budget`() =
        runTest(timeout = 30.seconds) {
            // The sender publishes our CEP-41 answers; the call used to wait for it with no limit
            // before aborting, so one publish that never returned held the call forever.
            val fixture = fixture { error("a subscription has no response to give") }
            fixture.start()
            var publishes = 0
            val stuckAfterTheRequest =
                object : CvmRelayPool {
                    override fun subscribe(
                        pubKey: HexKey,
                        kinds: IntArray,
                        onEvent: (Event) -> Unit,
                    ) = relays.subscribe(pubKey, kinds, onEvent)

                    override suspend fun publish(event: Event) {
                        if (publishes++ == 0) relays.publish(event) else awaitCancellation()
                    }
                }
            val client =
                CvmMcpClient(
                    CvmTransport(
                        relays = stuckAfterTheRequest,
                        signers = DualSigner(clientSigner, clientSigner),
                        serverPubKey = serverSigner.pubKey,
                        crypto = plaintext,
                    ),
                )

            val result =
                coroutineScope {
                    val pending = async { client.callTool("sub", timeoutMs = 5_000, timeoutMode = TimeoutMode.TOTAL) }
                    yield()
                    listOf(
                        OpenStreamFrame.start(firstCallToken(), 1.0),
                        OpenStreamFrame.ping(firstCallToken(), 2.0, nonce = "probe-1"),
                    ).forEach { fixture.reply(it.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64)) }
                    pending.await()
                }

            assertNull(result.result, "the budget ended the call")
        }

    @Test
    fun `a stream the server closed is not aborted`() =
        runTest {
            val fixture = fixture { error("a subscription has no response to give") }
            fixture.start()

            coroutineScope {
                val pending = async { client().callTool("sub", timeoutMs = 5_000, timeoutMode = TimeoutMode.TOTAL) }
                yield()
                listOf(
                    OpenStreamFrame.start(firstCallToken(), 1.0),
                    OpenStreamFrame.close(firstCallToken(), 2.0),
                ).forEach { fixture.reply(it.envelope.toNotification(), clientSigner.pubKey, "0".repeat(64)) }
                pending.await()
            }

            assertTrue(framesSentFor(firstCallToken()).none { it is OpenStreamFrame.Abort })
        }

    @Test
    fun `call ids are neither zero-based nor shared between concurrent calls`() =
        runTest {
            // A sequential id from 0 told anyone who saw one how many calls the session had made
            // and what the next would be, and `nextId++` raced between concurrent calls.
            val client = client()
            val fixture = fixture { request -> JsonRpcSuccess(request.id, buildJsonObject {}) }
            fixture.start()

            coroutineScope {
                val calls = List(8) { i -> async { client.callTool("t$i", timeoutMs = 5_000) } }
                while (calls.any { !it.isCompleted }) {
                    yield()
                    fixture.pump()
                    yield()
                }
                calls.forEach { assertFalse(it.await().isError) }
            }

            val ids =
                relays.published
                    .filter { it.kind == CvmKinds.MESSAGE }
                    .mapNotNull { (CvmMessageEvent.fromOrNull(it)?.message() as? JsonRpcRequest)?.id as? JsonRpcId.Num }
                    .map { it.value }
            assertEquals(8, ids.size)
            assertEquals(8, ids.toSet().size, "every call has its own id: $ids")
            assertTrue(ids.none { it < 8 }, "ids start at a random point, not at 0: $ids")
        }

    @Test
    fun `initialize completes the handshake and sends initialized`() =
        runTest {
            val fixture =
                fixture { request ->
                    JsonRpcSuccess(
                        request.id,
                        buildJsonObject { put("protocolVersion", JsonPrimitive(CvmMcpClient.PROTOCOL_VERSION)) },
                    )
                }
            fixture.start()

            coroutineScope {
                val pending = async { client().initialize() }
                yield()
                fixture.pump()
                pending.await()
            }

            // The notification rides after the response, unsubscribed, so it
            // shows up on the wire rather than in a correlation slot.
            val methods =
                relays.published.mapNotNull { event ->
                    runCatching { JsonRpcCodec.decode(event.content) }.getOrNull()
                }
            assertTrue(
                methods.any { it is com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcNotification && it.method == McpMethods.INITIALIZED },
                "the client must tell the server it is ready",
            )
        }
}
