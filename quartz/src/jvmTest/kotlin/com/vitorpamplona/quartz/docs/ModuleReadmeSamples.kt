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
package com.vitorpamplona.quartz.docs

import com.vitorpamplona.quartz.nip01Core.cache.interning.InterningEventStore
import com.vitorpamplona.quartz.nip01Core.cache.projection.ProjectionState
import com.vitorpamplona.quartz.nip01Core.cache.projection.filterItems
import com.vitorpamplona.quartz.nip01Core.cache.projection.project
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventCollector
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.ObservableEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration.Companion.minutes

/**
 * The code blocks of quartz/README.md, compiled. DocSnippetsTest fails when a block of that guide
 * is not found here verbatim, so edit a sample here first and copy it into the guide after
 * `spotlessApply` has formatted it. Its Compose UI block is marked `no-compile`: Quartz has no
 * Compose UI to build it against. Nothing calls these functions: compiling them is the check.
 */
@Suppress("unused", "UNUSED_VARIABLE", "UNUSED_PARAMETER")
private object ModuleReadmeSamples {
    object AppGraph {
        // application-wide scope
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        // the local db
        val sqlite = EventStore(dbName = "demo-events.db")

        // the local cache that keeps only one copy of each event in memory
        val interned = InterningEventStore(sqlite)

        // the observable db, that you can produce flows that auto update
        val db = ObservableEventStore(interned)

        // the client to access relays
        val client = NostrClient(websocketBuilder = KtorWebSocket.Builder())

        // sends all events, regardless of the subscription, to the local db
        val collector =
            EventCollector(client) { event, _ ->
                scope.launch {
                    val _ = runCatching { db.insert(event) }
                }
            }

        // update this variable when a user logs in, starts with a guest
        var signer: NostrSigner = NostrSignerInternal(KeyPair())

        init {
            // Periodic NIP-40 sweep — drops expired events from SQLite and
            // emits StoreChange.DeleteExpired so live projections drop them
            // too. Without this the on-disk store grows monotonically.
            scope.launch {
                while (isActive) {
                    delay(15.minutes)
                    val _ = runCatching { db.deleteExpiredEvents() }
                }
            }
        }
    }

    // Stand-in for androidx.lifecycle's ViewModel, which Quartz doesn't depend on.
    abstract class ViewModel {
        val viewModelScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    }

    class NotesFeed(
        private val db: ObservableEventStore,
        private val client: NostrClient,
    ) {
        private val subId = newSubId()
        private val filter = Filter(kinds = listOf(TextNoteEvent.KIND), limit = 100)
        val relays =
            setOf(
                "wss://relay.damus.io".normalizeRelayUrl(),
                "wss://nos.lol".normalizeRelayUrl(),
                "wss://relay.nostr.band".normalizeRelayUrl(),
            )

        val notes: Flow<ProjectionState<TextNoteEvent>> =
            db
                .project<TextNoteEvent>(filter)
                .filterItems { it.value.isNewThread() }
                .onStart { client.subscribe(subId, relays.associateWith { listOf(filter) }) }
                .onCompletion { client.unsubscribe(subId) }
    }

    class FeedViewModel(
        private val db: ObservableEventStore,
        private val client: NostrClient,
    ) : ViewModel() {
        val notesFeed = NotesFeed(db, client)

        val feed =
            notesFeed
                .notes
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProjectionState.Loading)

        fun send(
            text: String,
            signer: NostrSigner,
        ) {
            viewModelScope.launch {
                val signed = signer.sign<TextNoteEvent>(TextNoteEvent.build(text))
                // Hits the bus → projection picks it up alongside any inbound relay copy.
                db.insert(signed)
                client.publish(signed, notesFeed.relays)
            }
        }
    }

    /**
     * Ktor-based [WebSocket] for talking to a Nostr relay.
     *
     * Quartz exposes [WebsocketBuilder] as the only seam between its relay-pool
     * and the underlying transport, so all this class has to do is open a Ktor
     * websocket session, forward incoming text frames to [out], and let Quartz
     * drive sends.
     */
    class KtorWebSocket(
        private val url: NormalizedRelayUrl,
        private val httpClient: HttpClient,
        private val out: WebSocketListener,
    ) : WebSocket {
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private var session: DefaultWebSocketSession? = null
        private var readerJob: Job? = null

        override fun needsReconnect(): Boolean = session == null

        override fun connect() {
            readerJob =
                scope.launch {
                    try {
                        val s = httpClient.webSocketSession(urlString = url.url)
                        session = s
                        out.onOpen(0, false)

                        for (frame in s.incoming) {
                            if (frame is Frame.Text) {
                                out.onMessage(frame.readText())
                            }
                        }

                        val reason = s.closeReason.await()
                        out.onClosed(
                            code =
                                reason?.code?.toInt() ?: CloseReason.Codes.NORMAL.code
                                    .toInt(),
                            reason = reason?.message ?: "",
                        )
                    } catch (t: Throwable) {
                        out.onFailure(t, null, null)
                    } finally {
                        session = null
                    }
                }
        }

        override fun disconnect() {
            val s = session
            session = null
            readerJob?.cancel()
            readerJob = null
            if (s != null) {
                runBlocking { s.close(CloseReason(CloseReason.Codes.NORMAL, "client disconnect")) }
            }
            scope.cancel()
        }

        override fun send(msg: String): Boolean {
            val s = session ?: return false
            scope.launch { s.send(msg) }
            return true
        }

        /**
         * The factory Quartz hands to [com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient].
         * One [HttpClient] is shared by every relay in the pool.
         */
        class Builder(
            private val httpClient: HttpClient = defaultClient(),
        ) : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = KtorWebSocket(url, httpClient, out)

            companion object {
                fun defaultClient() =
                    HttpClient(CIO) {
                        install(WebSockets)
                    }
            }
        }
    }
}
