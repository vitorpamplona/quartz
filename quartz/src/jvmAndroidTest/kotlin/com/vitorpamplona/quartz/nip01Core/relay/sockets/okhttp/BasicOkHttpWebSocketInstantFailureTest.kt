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
package com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import java.net.ConnectException
import kotlin.test.Test
import kotlin.test.assertEquals
import okhttp3.WebSocketListener as OkHttpListener

/** A dial refused before OkHttp has handed its socket back is still reported, or nobody learns of it. */
class BasicOkHttpWebSocketInstantFailureTest {
    private class DeadSocket(
        private val request: Request,
    ) : WebSocket {
        override fun request() = request

        override fun queueSize() = 0L

        override fun send(text: String) = false

        override fun send(bytes: ByteString) = false

        override fun close(
            code: Int,
            reason: String?,
        ) = false

        override fun cancel() = Unit
    }

    /** Refuses every dial from inside [newWebSocket]. */
    private class Refusing : OkHttpClient() {
        override fun newWebSocket(
            request: Request,
            listener: OkHttpListener,
        ): WebSocket = DeadSocket(request).also { listener.onFailure(it, ConnectException("refused"), null) }
    }

    private class Failure : WebSocketListener {
        val told = CompletableDeferred<String?>()

        override fun onOpen(
            pingMillis: Int,
            compression: Boolean,
        ) = Unit

        override suspend fun onMessage(text: String) = Unit

        override fun onClosed(
            code: Int,
            reason: String,
        ) = Unit

        override fun onFailure(
            t: Throwable,
            code: Int?,
            response: String?,
        ) {
            told.complete(t.message)
        }
    }

    @Test
    fun aDialRefusedAtOnceIsReported() =
        runBlocking {
            val url = RelayUrlNormalizer.normalize("ws://127.0.0.1:9/")
            val client = Refusing()
            // The report races the end of connect(): once is not enough to lose it.
            val lost =
                List(500) {
                    val failure = Failure()
                    BasicOkHttpWebSocket(url, { client }, failure).connect()
                    failure
                }.count { withTimeoutOrNull(500) { it.told.await() } != "refused" }
            assertEquals(0, lost)
        }
}
