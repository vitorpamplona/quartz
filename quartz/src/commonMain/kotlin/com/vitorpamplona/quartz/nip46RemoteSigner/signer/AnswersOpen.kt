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
package com.vitorpamplona.quartz.nip46RemoteSigner.signer

import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Which relays have the signer's answers, the subscription [subId], open on their current connection.
 *
 * Kind 24133 is ephemeral, so an answer that comes before that reaches nobody, and the signer ignores
 * the same request when it is sent again. A relay may well pass the request on first: one that works
 * on each frame on its own, or that refuses the REQ until the client signs in (NIP-42).
 */
internal class AnswersOpen(
    private val client: INostrClient,
    private val subId: String,
) : RelayConnectionListener {
    private val open = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    override fun onConnecting(relay: IRelayClient) = open.update { it - relay.url }

    override fun onDisconnected(relay: IRelayClient) = open.update { it - relay.url }

    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        when (msg) {
            is EoseMessage -> {
                if (msg.subId == subId) open.update { it + relay.url }
            }

            is ClosedMessage -> {
                if (msg.subId == subId) open.update { it - relay.url }
            }

            else -> {}
        }
    }

    /**
     * Waits until those of [relays] that are connected, at least one, have it open. For at most
     * [MAX_WAIT_MS]: a relay that sends no EOSE by then is asked anyway, now and for the rest of its
     * connection.
     */
    suspend fun await(relays: Set<NormalizedRelayUrl>) {
        withTimeoutOrNull(MAX_WAIT_MS) {
            combine(open, client.connectedRelaysFlow()) { open, connected ->
                val up = relays.filter { it in connected }
                up.isNotEmpty() && open.containsAll(up)
            }.first { it }
        } ?: client.connectedRelaysFlow().value.let { connected -> open.update { it + relays.filter { relay -> relay in connected } } }
    }

    private companion object {
        const val MAX_WAIT_MS = 3_000L
    }
}
