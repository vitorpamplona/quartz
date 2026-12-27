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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CountResult
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.EventSourceServer
import com.vitorpamplona.quartz.nip01Core.relay.server.FanoutExecutor
import com.vitorpamplona.quartz.nip01Core.relay.server.LiveFrameSink
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.RelayServerListener
import com.vitorpamplona.quartz.nip01Core.relay.server.RelaySession
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.EventIngest
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.EventSource
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.LiveEventStore
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.LiveListener
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.LiveSubscription
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.LiveSubscriptionBackend
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.RequestContext
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.SessionBackend
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.RelayLimits
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.RawEvent
import com.vitorpamplona.quartz.nip01Core.store.conformance.ConformanceCorpus
import com.vitorpamplona.quartz.nip01Core.store.conformance.StoreConformance
import com.vitorpamplona.quartz.nip01Core.store.sqlite.DefaultIndexingStrategy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip45Count.HyperLogLog
import com.vitorpamplona.quartz.nip50Search.SearchQuery
import com.vitorpamplona.quartz.nip50Search.strippingSearchExtensions
import com.vitorpamplona.quartz.nip86RelayManagement.server.BanStore
import com.vitorpamplona.quartz.nip86RelayManagement.server.Nip86HttpHandler
import com.vitorpamplona.quartz.nip86RelayManagement.server.Nip86Server
import com.vitorpamplona.quartz.utils.TimeUtils
import io.ktor.http.ContentType
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.netty.channel.EventLoop
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlin.test.assertTrue
import io.netty.channel.Channel as NettyChannel

/**
 * The code blocks of quartz/RELAY.md, compiled. DocSnippetsTest fails when a RELAY.md block is
 * not found here verbatim, so edit a sample here first and copy it into the guide after
 * `spotlessApply` has formatted it. Nothing calls these functions: compiling them is the check.
 * The guide's testing example is MyRelayTest, beside this file, and runs.
 */
@Suppress("unused", "UNUSED_VARIABLE", "UNUSED_PARAMETER", "UNUSED_EXPRESSION")
private object RelayDocSamples {
    object QuickStart {
        fun main() {
            val store = EventStore(dbName = "relay-events.db")
            val server = NostrServer(store)

            embeddedServer(Netty, port = 7777) {
                install(WebSockets)

                routing {
                    webSocket("/") {
                        // One queue and one writer per connection: clients rely on the order of the frames.
                        val outgoingFrames = Channel<String>(Channel.UNLIMITED)
                        launch { for (json in outgoingFrames) send(Frame.Text(json)) }

                        server.serve(send = { json -> outgoingFrames.trySend(json) }) { session ->
                            for (frame in incoming) {
                                if (frame is Frame.Text) {
                                    session.receive(frame.readText())
                                }
                            }
                        }
                        outgoingFrames.close()
                    }
                }
            }.start(wait = true)
        }
    }

    class LoopSessions(
        private val loop: EventLoop,
    ) : FanoutExecutor {
        override fun execute(task: () -> Unit) = loop.execute(task)
    }

    class SocketSink(
        private val channel: NettyChannel,
        override val liveExecutor: LoopSessions,
    ) : LiveFrameSink {
        override fun liveEvent(
            framePrefix: String,
            body: String,
        ) {
            // Called on channel.eventLoop(): write directly.
        }

        // message/raw still arrive from the engine's coroutines.
        override fun message(message: Message) {}

        override fun raw(json: String) {}
    }

    fun sqliteStore() {
        val store = EventStore(dbName = "relay-events.db")
    }

    fun inMemoryStore() {
        val store = EventStore(null)
    }

    fun indexingStrategy() {
        val store =
            EventStore(
                dbName = "relay-events.db",
                indexStrategy =
                    DefaultIndexingStrategy(
                        indexEventsByCreatedAtAlone = false,
                        indexTagsByCreatedAtAlone = false,
                        indexTagsWithKindAndPubkey = false,
                        useAndIndexIdOnOrderBy = false,
                        indexFullTextSearch = true,
                    ),
            )
    }

    // Stand-ins for app code the RELAY.md samples call.
    interface SearchApi {
        fun search(
            terms: String,
            domain: String?,
            language: String?,
            viewer: HexKey?,
        ): List<Event>
    }

    val searchApi: SearchApi get() = TODO()
    val relay: NormalizedRelayUrl get() = TODO()

    object NonStorage {
        class SearchEventSource(
            private val backend: SearchApi,
        ) : EventSource {
            override fun events(
                ctx: RequestContext,
                filters: List<Filter>,
            ): Flow<Event> =
                flow {
                    // ctx says who is asking — score/restrict results from their perspective.
                    val viewer = ctx.authenticatedUsers.firstOrNull()
                    filters.forEach { f ->
                        f.search?.let { raw ->
                            val q = SearchQuery.parse(raw)
                            backend
                                .search(q.terms, domain = q.domain, language = q.language, viewer = viewer)
                                .forEach { emit(it) }
                        }
                    }
                }
            // COUNT defaults to counting events(); override for a cheaper backend count.
        }

        fun main() {
            val server =
                EventSourceServer(
                    source = SearchEventSource(searchApi),
                    policyBuilder = { VerifyPolicy + FullAuthPolicy(relay) }, // optional NIP-42 gating
                )

            embeddedServer(Netty, port = 7777) {
                install(WebSockets)
                routing {
                    webSocket("/") {
                        val outgoingFrames = Channel<String>(Channel.UNLIMITED)
                        launch { for (json in outgoingFrames) send(Frame.Text(json)) }

                        server.serve(send = { json -> outgoingFrames.trySend(json) }) { session ->
                            for (frame in incoming) {
                                if (frame is Frame.Text) session.receive(frame.readText())
                            }
                        }
                        outgoingFrames.close()
                    }
                }
            }.start(wait = true)
        }
    }

    class TimedBackend(
        private val store: LiveEventStore,
    ) : LiveSubscriptionBackend,
        SessionBackend by store {
        override fun openSubscription(
            ctx: RequestContext,
            filters: List<Filter>,
            onLive: LiveListener,
        ): LiveSubscription {
            val inner = store.openSubscription(ctx, filters) { event, body -> if (admits(event)) onLive.onLive(event, body) }
            return object : LiveSubscription by inner {
                override suspend fun replayRaw(
                    onEachStored: (RawEvent) -> Unit,
                    onEose: () -> Unit,
                ) = timed { inner.replayRaw(onEachStored, onEose) }

                // The path for sessions whose policy screens events: gate it too.
                override suspend fun replay(
                    onEach: (Event) -> Unit,
                    onEose: () -> Unit,
                ) = timed { inner.replay(onEach, onEose) }
            }
        }

        fun admits(event: Event): Boolean = true

        suspend fun <T> timed(block: suspend () -> T): T = block()
    }

    fun verifyPolicy(store: EventStore) {
        val server = NostrServer(store) // Uses VerifyPolicy by default
    }

    fun emptyPolicy(store: EventStore) {
        val server = NostrServer(store, policyBuilder = { EmptyPolicy })
    }

    fun fullAuthPolicy(store: EventStore) {
        val server =
            NostrServer(
                store = store,
                policyBuilder = {
                    VerifyPolicy + FullAuthPolicy(relay = "wss://myrelay.example.com/".normalizeRelayUrl())
                },
            )
    }

    fun composing(store: EventStore) {
        val server =
            NostrServer(
                store = store,
                policyBuilder = {
                    VerifyPolicy + FullAuthPolicy(relay = "wss://myrelay.example.com/".normalizeRelayUrl())
                },
            )
    }

    class KindWhitelistPolicy(
        private val allowedKinds: Set<Int>,
    ) : IRelayPolicy {
        override fun onConnect(
            scope: RequestContext,
            send: (Message) -> Unit,
        ) { }

        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> =
            if (cmd.event.kind in allowedKinds) {
                PolicyResult.Accepted(cmd)
            } else {
                PolicyResult.Rejected("blocked: kind ${cmd.event.kind} not allowed")
            }

        override fun accept(cmd: ReqCmd) = PolicyResult.Accepted(cmd)

        override fun accept(cmd: CountCmd) = PolicyResult.Accepted(cmd)

        override fun accept(cmd: AuthCmd) = PolicyResult.Accepted(cmd)
    }

    fun useIt(store: EventStore) {
        val server =
            NostrServer(
                store = store,
                policyBuilder = {
                    VerifyPolicy + KindWhitelistPolicy(allowedKinds = setOf(0, 1, 3, 7, 30023))
                },
            )
    }

    fun searchQuery(filter: Filter) {
        val q = SearchQuery.parse(filter.search) // "best apps domain:example.com nsfw:false"
        q.terms // "best apps"
        q.domain // "example.com"
        q.nsfwIncluded // false  (NIP-50 default is true when the token is absent)
    }

    fun searchIsFilterLocal(
        store: IEventStore,
        ingest: EventIngest,
    ) {
        val live =
            LiveEventStore(
                store,
                ingest,
                LiveEventStore.DEFAULT_MAX_HELD_BEFORE_EOSE,
                writeIsFilterLocal = { it.kind != ContactListEvent.KIND },
                // Only extensions, no text: the view is a fact of each event plus the follow lists above.
                searchIsFilterLocal = { it.strippingSearchExtensions().search.isNullOrBlank() },
            )
    }

    class DomainPolicy(
        private val allowedDomains: Set<String>,
    ) : IRelayPolicy by EmptyPolicy {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
            cmd.filters.forEach { f ->
                val q = SearchQuery.parse(f.search)
                if (q.domain != null && q.domain !in allowedDomains) {
                    return PolicyResult.Rejected(
                        MachineReadablePrefix.RESTRICTED.format("domain not searchable"),
                    )
                }
            }
            return PolicyResult.Accepted(cmd)
        }
    }

    fun wireHelpers(text: String) {
        val cmd = Command.fromJson(text) // ["REQ", "sub", {...}] -> ReqCmd
        val json = EoseMessage("sub").toJson()
        val msg = Message.fromJson(json)
    }

    fun reasons(
        session: RelaySession,
        event: Event,
        subId: String,
    ) {
        session.send(OkMessage.rejected(event.id, MachineReadablePrefix.AUTH_REQUIRED, "log in first"))
        session.send(ClosedMessage.of(subId, MachineReadablePrefix.RESTRICTED, "not allowed yet"))
        MachineReadablePrefix.parse("rate-limited: slow down") // -> RATE_LIMITED
    }

    suspend fun conformance(
        reference: IEventStore,
        candidate: IEventStore,
    ) {
        val corpus = ConformanceCorpus.generate(ConformanceCorpus.Config(size = 5_000))
        StoreConformance.load(reference, corpus) // EventStore(null)
        StoreConformance.load(candidate, corpus) // your store
        val report = StoreConformance.compare(reference, candidate, StoreConformance.battery(corpus))
        assertTrue(report.ok, report.summary())
    }

    fun limits(
        store: EventStore,
        relay: NormalizedRelayUrl,
    ) {
        val limits =
            RelayLimits(
                maxMessageLength = 65_536,
                maxSubscriptions = 20,
                maxFilters = 10,
                maxLimit = 500,
                maxContentLength = 8_196,
                maxEventTags = 2_000,
                createdAtUpperLimit = TimeUtils.now() + 900,
                authRequired = true,
            )

        val server = NostrServer(store, policyBuilder = { VerifyPolicy + FullAuthPolicy(relay) }, limits = limits)
    }

    fun Route.nip11(server: NostrServer) {
        val info =
            Nip11RelayInformation(
                name = "My Relay",
                supported_nips = listOf("1", "11", "42", "45"),
                limitation = server.limits?.toNip11Limitation(),
            )

        // Ktor: answer GET / when the client asks for application/nostr+json
        get("/") {
            call.respondText(info.toJson(), ContentType.parse(Nip11RelayInformation.CONTENT_TYPE))
        }
    }

    class HllSource(
        private val store: IEventStore,
        private val source: EventSource,
    ) : EventSource by source {
        override suspend fun countResult(
            ctx: RequestContext,
            filters: List<Filter>,
        ): CountResult {
            val filter = filters.first()
            val hll = HyperLogLog.builderFor(filter) ?: return CountResult(count(ctx, filters))
            store.query<Event>(filter) { event -> hll.add(event.pubKey) }
            return hll.toCountResult() // count = estimate, approximate = true, hll = registers
        }
    }

    suspend fun nip86(
        banStore: BanStore,
        info: Nip86Server.InfoHolder,
        purge: suspend (Filter) -> Unit,
        admins: Set<HexKey>,
        authorization: String?,
    ): Reply {
        val handler = Nip86HttpHandler(Nip86Server(banStore, info, purge, admins), "https://relay.example.com/")

        handler.preauthorize(authorization)?.let { refusal -> return respond(refusal) } // 401 / 403
        val body = readBodyAtMost(handler.maxBodyBytes) // the adapter bounds the read
        respond(handler.handle(authorization, body))
        return Reply
    }

    // Stand-ins for the HTTP adapter the NIP-86 sample runs in.
    object Reply

    fun respond(response: Nip86HttpHandler.Response): Reply = Reply

    fun readBodyAtMost(maxBytes: Int): ByteArray = ByteArray(0)

    class Counter {
        fun inc() {}

        fun dec() {}
    }

    class Metrics {
        val connections = Counter()
    }

    fun observability(
        store: EventStore,
        metrics: Metrics,
    ) {
        val server =
            NostrServer(
                store = store,
                listener =
                    object : RelayServerListener {
                        override fun onConnect(connectionId: Long) = metrics.connections.inc()

                        override fun onDisconnect(connectionId: Long) = metrics.connections.dec()
                    },
            )
        server.activeConnections // Long, current count
    }
}
