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
package com.vitorpamplona.quartz.nip01Core.relay

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.IAuthStatus
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.testing.FakeRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/*
 * Scripted INostrClient fakes shared by the relay-accessory tests. FakePagingRelay (its own file)
 * serves a corpus page by page; these script a relay's answers more directly.
 */

/** Answers each COUNT with the messages [script] gives for its relay, each after its delay. */
internal class ScriptedCountClient(
    private val scope: CoroutineScope,
    private val script: (NormalizedRelayUrl, String) -> List<Pair<Long, Message>>,
) : INostrClient by EmptyNostrClient() {
    private val listeners = CopyOnWriteArrayList<RelayConnectionListener>()

    override fun addConnectionListener(listener: RelayConnectionListener) {
        listeners.add(listener)
    }

    override fun removeConnectionListener(listener: RelayConnectionListener) {
        listeners.remove(listener)
    }

    override fun count(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
    ) {
        val relay = filters.keys.single()
        val relayClient = FakeRelayClient(relay)
        scope.launch {
            for ((delayMs, msg) in script(relay, subId)) {
                delay(delayMs)
                listeners.forEach { it.onIncomingMessage(relayClient, "", msg) }
            }
        }
    }
}

/** Drops the connection under its first [drops] `REQ`s, then serves [corpus] by id. */
internal class DropsFirst(
    private val scope: CoroutineScope,
    private val corpus: List<Event>,
    private val drops: Int,
    private val extra: List<Event> = emptyList(),
    private val closesAfterEose: Boolean = false,
) : INostrClient by EmptyNostrClient() {
    @Volatile var requests = 0

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) {
        val (relay, relayFilters) = filters.entries.single()
        val req = ++requests
        scope.launch {
            if (req <= drops) {
                listener?.onCannotConnect(relay, "WebSocket Failure: EOFException", relayFilters)
            } else {
                (corpus.filter { e -> relayFilters.any { it.match(e) } } + extra).forEach { listener?.onEvent(it, false, relay, relayFilters) }
                listener?.onEose(relay, relayFilters)
                if (closesAfterEose) listener?.onClosed("", relay, relayFilters)
            }
        }
    }
}

/**
 * Serves [corpus] by id, an event every [everyMs], to at most [limit] `REQ`s at once. One past
 * that is closed, or ignored when [silent], as a relay does past its subscription limit.
 */
internal class LimitsReqs(
    private val scope: CoroutineScope,
    private val corpus: List<Event>,
    private val limit: Int,
    private val everyMs: Long,
    private val silent: Boolean = false,
) : INostrClient by EmptyNostrClient() {
    private val open = AtomicInteger()

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) {
        val (relay, relayFilters) = filters.entries.single()
        if (open.incrementAndGet() > limit) {
            open.decrementAndGet()
            if (!silent) listener?.onClosed("rate-limited: too many concurrent REQs", relay, relayFilters)
            return
        }
        scope.launch {
            for (event in corpus.filter { e -> relayFilters.any { it.match(e) } }) {
                delay(everyMs)
                listener?.onEvent(event, false, relay, relayFilters)
            }
            open.decrementAndGet()
            listener?.onEose(relay, relayFilters)
        }
    }
}

/**
 * Serves [corpus] by id to a signed-in reader and answers anyone else through [refuse]. Its
 * NIP-42 responder signs in on each refusal when [signsIn]. The connection drops under the first
 * [dropsAfterAuth] signed-in `REQ`s, and the next one starts signed out, as a socket does.
 */
internal class GatesReads(
    private val scope: CoroutineScope,
    private val corpus: List<Event>,
    private var dropsAfterAuth: Int = 0,
    private val signsIn: Boolean = true,
    private val refuse: suspend (SubscriptionListener, NormalizedRelayUrl, List<Filter>) -> Unit,
) : INostrClient by EmptyNostrClient() {
    @Volatile var requests = 0

    @Volatile var signIns = 0

    private val state = MutableStateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>>(persistentMapOf())

    private val responder =
        object : IAuthStatus {
            override val authStateFlow = state

            override fun hasFinishedAuthentication(relay: NormalizedRelayUrl) = true
        }

    override fun authResponders(): Set<IAuthStatus> = if (signsIn) setOf(responder) else emptySet()

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) {
        val (relay, relayFilters) = filters.entries.single()
        requests++
        if (listener == null) return
        scope.launch {
            if (state.value[relay]?.phase != RelayAuthSnapshot.Phase.AUTHENTICATED) {
                refuse(listener, relay, relayFilters)
                // A signature takes a while; a REQ meanwhile is refused too.
                if (signsIn && state.value[relay] == null) {
                    signIns++
                    state.value = state.value.putting(relay, RelayAuthSnapshot(RelayAuthSnapshot.Phase.SIGNING, null))
                    delay(300)
                    state.value = state.value.putting(relay, RelayAuthSnapshot(RelayAuthSnapshot.Phase.AUTHENTICATED, null, successCount = 1))
                }
            } else if (dropsAfterAuth-- > 0) {
                state.value = state.value.removing(relay)
                listener.onCannotConnect(relay, "WebSocket Failure: EOFException", relayFilters)
            } else {
                corpus.filter { e -> relayFilters.any { it.match(e) } }.forEach { listener.onEvent(it, false, relay, relayFilters) }
                listener.onEose(relay, relayFilters, null)
            }
        }
    }
}
