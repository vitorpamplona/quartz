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
package com.vitorpamplona.quartz.nip01Core.relay.client

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import java.util.Collections

/** Records every frame; opens at once on connect unless [openOnConnect] is false. */
internal class RecordingSockets(
    val openOnConnect: Boolean,
) : WebsocketBuilder {
    val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())
    lateinit var listener: WebSocketListener
    var onSend: (String) -> Unit = {}

    override fun build(
        url: NormalizedRelayUrl,
        out: WebSocketListener,
    ): WebSocket {
        listener = out
        return object : WebSocket {
            override fun needsReconnect() = false

            override fun connect() {
                if (openOnConnect) out.onOpen(0, false)
            }

            override fun disconnect() {}

            override fun send(msg: String): Boolean {
                sent.add(msg)
                onSend(msg)
                return true
            }
        }
    }

    fun kinds(): List<String> = synchronized(sent) { sent.map { it.substringAfter("[\"").substringBefore('"') + ":" + it.split('"').getOrElse(3) { "" } } }
}
