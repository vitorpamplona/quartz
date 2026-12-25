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
package com.vitorpamplona.quartz.nip01Core.relay.client.stats

import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NotifyMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.bytesUsedInMemory
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap

/** As many relays as [RelayStats] keeps; the `LruCache` it replaced held the same. */
private const val MAX_RELAYS = 1000

class RelayStats(
    val client: INostrClient,
) {
    /**
     * Read on every frame in and out of every relay, written once per relay. A concurrent map,
     * so a frame costs a lock-free lookup; the `LruCache` this replaced took one global lock per
     * frame, which every relay's receive coroutine and every sending thread contended on.
     * Bounded at [MAX_RELAYS] by [evictOne].
     */
    private val innerCache = ConcurrentMap<NormalizedRelayUrl, RelayStat>()

    fun snapshot(): Map<NormalizedRelayUrl, RelayStat> = innerCache.snapshot()

    fun get(url: NormalizedRelayUrl): RelayStat = innerCache[url] ?: create(url)

    private fun create(url: NormalizedRelayUrl): RelayStat {
        val stat = innerCache.getOrPut(url) { RelayStat() }
        if (innerCache.size() > MAX_RELAYS) evictOne(keep = url)
        return stat
    }

    /**
     * Drops the stats of the relay touched longest ago (by connection attempt or drop) that is
     * not connected now; only runs when a new relay pushes the map past [MAX_RELAYS].
     */
    private fun evictOne(keep: NormalizedRelayUrl) {
        val connected = client.connectedRelaysFlow().value
        var oldest: NormalizedRelayUrl? = null
        var oldestAt = Long.MAX_VALUE
        for ((url, stat) in innerCache.asMap()) {
            if (url == keep || url in connected) continue
            if (stat.touchedAt < oldestAt) {
                oldestAt = stat.touchedAt
                oldest = url
            }
        }
        oldest?.let { innerCache.remove(it) }
    }

    private val clientListener =
        object : RelayConnectionListener {
            override fun onConnecting(relay: IRelayClient) {
                super.onConnecting(relay)
                with(get(relay.url)) {
                    touchedAt = TimeUtils.now()
                    newConnection()
                }
            }

            override fun onConnected(
                relay: IRelayClient,
                pingMillis: Int,
                compressed: Boolean,
            ) {
                with(get(relay.url)) {
                    pingInMs = pingMillis
                    compression = compressed
                    connectionCompleted()
                }
            }

            override fun onCannotConnect(
                relay: IRelayClient,
                errorMessage: String,
            ) {
                get(relay.url).newError(errorMessage)
            }

            override fun onDisconnected(relay: IRelayClient) {
                get(relay.url).touchedAt = TimeUtils.now()
            }

            override fun onSent(
                relay: IRelayClient,
                cmdStr: String,
                cmd: Command,
                success: Boolean,
            ) {
                get(relay.url).addBytesSent(cmdStr.bytesUsedInMemory())
            }

            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                val stat = get(relay.url)

                stat.addBytesReceived(msgStr.bytesUsedInMemory())

                when (msg) {
                    is NoticeMessage -> {
                        stat.newNotice(msg.message)
                    }

                    is NotifyMessage -> {
                        stat.newNotice("Notify user: " + msg.message)
                    }

                    is OkMessage -> {
                        if (!msg.success) {
                            stat.newNotice("Rejected event ${msg.eventId}: ${msg.message}")
                        }
                    }

                    is ClosedMessage -> {
                        stat.newNotice("Subscription closed: ${msg.subId} ${msg.message}")
                    }
                }
            }
        }

    init {
        Log.d("RelayStats", "Init, Subscribe")
        client.addConnectionListener(clientListener)
    }

    fun destroy() {
        // makes sure to run
        Log.d("RelayStats", "Destroy, Unsubscribe")
        client.removeConnectionListener(clientListener)
    }
}
