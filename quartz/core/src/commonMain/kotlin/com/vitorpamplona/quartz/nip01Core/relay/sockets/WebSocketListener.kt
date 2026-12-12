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
package com.vitorpamplona.quartz.nip01Core.relay.sockets

import com.vitorpamplona.quartz.utils.InternalQuartzApi

/**
 * Interface to abstract the socket implementation.
 * Make sure onMessage appears in order of the receipt.
 */
interface WebSocketListener {
    fun onOpen(
        pingMillis: Int,
        compression: Boolean,
    )

    suspend fun onMessage(text: String)

    fun onClosed(
        code: Int,
        reason: String,
    )

    fun onFailure(
        t: Throwable,
        code: Int?,
        response: String?,
    )
}

/**
 * A listener that can take a message without its own guard, because the socket delivering it
 * catches and logs what it throws. A [WebSocketListener] that is also one of these is handed
 * messages through [onMessageUnguarded] by [deliverMessage].
 */
@InternalQuartzApi
interface UnguardedWebSocketListener : WebSocketListener {
    suspend fun onMessageUnguarded(text: String)
}

/**
 * How Quartz's own sockets deliver a message: they catch and log what this throws and keep
 * delivering, so an [UnguardedWebSocketListener] (a relay client's) can skip its own guard and
 * the continuation that guard costs per message. Any other listener gets
 * [WebSocketListener.onMessage], which stays guarded.
 */
@InternalQuartzApi
suspend fun WebSocketListener.deliverMessage(text: String) = if (this is UnguardedWebSocketListener) onMessageUnguarded(text) else onMessage(text)
