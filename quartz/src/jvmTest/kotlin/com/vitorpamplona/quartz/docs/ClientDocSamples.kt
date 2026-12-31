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
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetch
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirmDetailed
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishStream
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribeAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.KnownEventLookup
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip07BrowserSigner.Nip07Bridge
import com.vitorpamplona.quartz.nip07BrowserSigner.NostrSignerNip07
import com.vitorpamplona.quartz.nip07BrowserSigner.awaitAvailable
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/**
 * The code blocks of quartz/CLIENT.md, compiled. DocSnippetsTest fails when a CLIENT.md block is
 * not found here verbatim, so edit a sample here first and copy it into the guide after
 * `spotlessApply` has formatted it. The guide's imports are checked against this file's.
 * Nothing calls these functions: compiling them is the check.
 */
@Suppress("unused", "UNUSED_VARIABLE", "UNUSED_PARAMETER", "UNUSED_EXPRESSION", "UNUSED_ANONYMOUS_PARAMETER")
private object ClientDocSamples {
    // The guide's abridged copy of relay/sockets/: these compile on their own, so it is
    // KtorWebSocket below, overriding the real interfaces, that fails when they drift.
    object TransportInterfaces {
        // WebSocket — a single connection to a relay
        interface WebSocket {
            fun needsReconnect(): Boolean

            fun connect()

            fun disconnect()

            fun send(msg: String): Boolean
        }

        // WebsocketBuilder — factory that creates WebSocket instances
        interface WebsocketBuilder {
            fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket
        }

        // WebSocketListener — callbacks from the transport layer
        interface WebSocketListener {
            fun onOpen(
                pingMillis: Int,
                compression: Boolean,
            )

            suspend fun onMessage(text: String) // must deliver messages in order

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
    }

    class KtorWebSocket(
        private val url: NormalizedRelayUrl,
        private val client: HttpClient,
        private val out: WebSocketListener,
    ) : WebSocket {
        private var session: DefaultClientWebSocketSession? = null
        private var job: Job? = null
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        override fun needsReconnect() = session == null

        override fun connect() {
            job =
                scope.launch {
                    try {
                        client.webSocket(url.url) {
                            session = this
                            out.onOpen(0, false)

                            try {
                                for (frame in incoming) {
                                    if (frame is Frame.Text) {
                                        out.onMessage(frame.readText())
                                    }
                                }
                            } finally {
                                val reason = closeReason.await()
                                session = null
                                out.onClosed(
                                    reason?.code?.toInt() ?: 1000,
                                    reason?.message ?: "Connection closed",
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        session = null
                        out.onFailure(e, null, e.message)
                    }
                }
        }

        override fun disconnect() {
            job?.cancel()
            job = null
            session = null
        }

        override fun send(msg: String): Boolean {
            val currentSession = session ?: return false
            return try {
                runBlocking { currentSession.send(Frame.Text(msg)) }
                true
            } catch (e: Exception) {
                false
            }
        }

        class Builder(
            private val client: HttpClient,
        ) : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ) = KtorWebSocket(url, client, out)
        }
    }

    object FlowApi {
        fun main() =
            runBlocking {
                // 1. Create the Ktor HTTP client with WebSocket support
                val httpClient =
                    HttpClient(CIO) {
                        install(WebSockets)
                    }

                // 2. Create the NostrClient
                val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
                val client = NostrClient(KtorWebSocket.Builder(httpClient), scope)

                // 3. Subscribe to text notes (kind 1) from a relay
                val flow =
                    client.subscribeAsFlow(
                        relay = "wss://nos.lol",
                        filter = Filter(kinds = listOf(1), limit = 20),
                    )

                // 4. Collect events as they arrive
                val job =
                    launch {
                        flow.collect { events ->
                            println("Got ${events.size} events so far")
                            events.forEach { event ->
                                println("  [${event.pubKey.take(8)}...] ${event.content.take(80)}")
                            }
                        }
                    }

                // Let it run for 10 seconds
                delay(10_000)
                job.cancel()

                // 5. Clean up
                client.disconnect()
                scope.cancel()
                httpClient.close()
            }
    }

    object CallbackApi {
        fun main() =
            runBlocking {
                val httpClient = HttpClient(CIO) { install(WebSockets) }
                val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
                val client = NostrClient(KtorWebSocket.Builder(httpClient), scope)

                // Define a listener for subscription events
                val listener =
                    object : SubscriptionListener {
                        override suspend fun onEvent(
                            event: Event,
                            isLive: Boolean,
                            relay: NormalizedRelayUrl,
                            forFilters: List<Filter>?,
                        ) {
                            val label = if (isLive) "LIVE" else "STORED"
                            println("[$label] ${event.pubKey.take(8)}...: ${event.content.take(80)}")
                        }

                        override fun onEose(
                            relay: NormalizedRelayUrl,
                            forFilters: List<Filter>?,
                        ) {
                            println("--- End of stored events from $relay ---")
                        }
                    }

                // Build filters per relay
                val filters =
                    mapOf(
                        RelayUrlNormalizer.normalize("wss://nos.lol") to
                            listOf(
                                Filter(kinds = listOf(1), limit = 50),
                            ),
                    )

                // Subscribe
                client.subscribe("my-feed", filters, listener)

                delay(15_000)

                // Unsubscribe and clean up
                client.unsubscribe("my-feed")
                client.disconnect()
                scope.cancel()
                httpClient.close()
            }
    }

    object Publish {
        fun main() =
            runBlocking {
                val httpClient = HttpClient(CIO) { install(WebSockets) }
                val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
                val client = NostrClient(KtorWebSocket.Builder(httpClient), scope)

                // 1. Create a key pair (generates random keys)
                val signer = NostrSignerInternal(KeyPair())
                println("Public key: ${signer.pubKey}")

                // 2. Build and sign a text note (kind 1)
                val event = signer.sign(TextNoteEvent.build("Hello from Quartz!"))
                println("Event ID: ${event.id}")

                // 3. Publish and wait for relay confirmation
                val accepted =
                    client.publishAndConfirm(
                        event = event,
                        relayList =
                            setOf(
                                "wss://nos.lol".normalizeRelayUrl(),
                                "wss://relay.damus.io".normalizeRelayUrl(),
                            ),
                    )

                println("Published: $accepted")

                // 4. Clean up
                client.disconnect()
                scope.cancel()
                httpClient.close()
            }
    }

    suspend fun publishDetailed(
        client: NostrClient,
        event: Event,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        val results = client.publishAndConfirmDetailed(event, relayList)
        results.forEach { (relay, success) ->
            println("  $relay: ${if (success) "accepted" else "rejected"}")
        }
    }

    suspend fun publishStream(
        client: NostrClient,
        relay: NormalizedRelayUrl,
        events: List<Event>,
    ) {
        val result =
            client.publishStream(relay, events.asFlow(), maxInFlight = 1024) { event, ok ->
                if (!ok.accepted) println("${event.id}: ${ok.message}")
            }
        println("${result.answered} answered, ${result.unanswered} unanswered, stalled=${result.stalled}")
    }

    suspend fun readExamples(
        client: NostrClient,
        pubkey: String,
    ) {
        // Every event matching the filter, deduped by id, until EOSE.
        val notes = client.fetchAll("wss://nos.lol", Filter(kinds = listOf(1), authors = listOf(pubkey), limit = 50))

        // The first match only; null when nothing arrives.
        val profile = client.fetchFirst("wss://nos.lol", Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubkey)))

        // More than the relay's per-REQ cap (often ~500): walks a created_at cursor page by page.
        val result =
            client.fetchAllPages("wss://nos.lol", listOf(Filter(kinds = listOf(1), authors = listOf(pubkey)))) { event ->
                println(event.id)
            }
        if (result.end != PagedFetchResult.End.DRAINED) println("Stopped early: ${result.end} ${result.message}")

        // NIP-45 COUNT; null when the relay doesn't support it.
        val followers = client.count("wss://nos.lol".normalizeRelayUrl(), Filter(kinds = listOf(3), tags = mapOf("p" to listOf(pubkey))))
        println("${notes.size} notes, profile: ${profile != null}, followers: ${followers?.count}")
    }

    fun filters() {
        // Latest 20 text notes
        Filter(kinds = listOf(1), limit = 20)

        // Metadata for specific authors
        Filter(
            kinds = listOf(0),
            authors =
                listOf(
                    "32e1827635450ebb3c5a7d12c1f8e7b2b514439ac10a67eef3d9fd9c5c68e245",
                ),
        )

        // Events since a timestamp
        Filter(kinds = listOf(1), since = 1700000000)

        // Events tagged with a specific pubkey
        Filter(
            kinds = listOf(1),
            tags = mapOf("p" to listOf("32e1827635450ebb3c5a7d12c1f8e7b2b514439ac10a67eef3d9fd9c5c68e245")),
        )

        // Full-text search (NIP-50, relay must support it)
        Filter(kinds = listOf(1), search = "bitcoin", limit = 10)
    }

    fun keys() {
        // Generate a new random key pair
        val keyPair = KeyPair()

        // Import an existing private key (32 bytes)
        val imported = KeyPair(privKey = "your-64-char-hex-private-key".hexToByteArray())

        // Read-only (public key only, cannot sign)
        val readOnly = KeyPair(pubKey = "your-64-char-hex-public-key".hexToByteArray())

        // Create a signer for signing events
        val signer = NostrSignerInternal(keyPair)
    }

    suspend fun localSigner(loadSavedSecret: () -> String?) {
        // Log in to the signer on this computer (NIP-5F): it asks the user to pick an account
        var secret: String? = loadSavedSecret()
        val client =
            Nip5fClient(
                connector = UnixSocketConnector(), // $NOSTR_SIGNER_SOCKET or ~/.local/share/nostr/signer.sock
                hello = { Nip5fClientHello(client = "my-tool", secret = secret) },
                onSecret = { secret = it }, // store it where only the user can read it
            )
        val pubKey = client.getPublicKey(listOf(Nip5fPermission("sign_event", 1)))
        val localSigner = NostrSignerSocket(pubKey, client)
    }

    suspend fun browserExtension(
        bridge: Nip07Bridge,
        savedPubKey: String,
        onLogin: (NostrSigner) -> Unit,
    ) {
        // `bridge` is WindowNostrBridge, the page's window.nostr
        if (bridge.awaitAvailable()) { // extensions inject late: waits up to 3 s, never prompts
            try {
                val extensionSigner = NostrSignerNip07.connect(bridge) // asks the user, returns the account
                onLogin(extensionSigner)
            } catch (e: SignerExceptions.ManuallyUnauthorizedException) {
                // the user said no
            }
        }

        // Next visit: the saved key, no prompt
        val restored = NostrSignerNip07(savedPubKey, bridge)
    }

    suspend fun placeOrder(
        client: NostrClient,
        signer: NostrSigner,
        listing: ClassifiedsEvent,
        totalInSats: Long,
        dmRelays: suspend (HexKey) -> Set<NormalizedRelayUrl>,
    ) {
        if (!listing.isPurchasable()) return

        val order =
            OrderCreationEvent.build(
                merchant = PTag(listing.pubKey),
                items = listOf(OrderItemTag(listing.address(), 1)),
                amountInSats = totalInSats,
                address = OrderAddress(name = "Ada Lovelace", line1 = "12 Market St", city = "Miami", country = "US"),
            )

        // One copy for the merchant and one for the buyer. Never `signer.sign(order)`: a signed kind 16 is a repost.
        val sent = NIP17Factory().createOrderNIP17(order, signer)
        sent.wraps.forEach { wrap ->
            wrap.recipientPubKey()?.let { client.publish(wrap, dmRelays(it)) }
        }
    }

    fun onOrderMessage(
        rumor: Event,
        amountsAsked: Map<OrderKey, Long>,
    ) {
        if (rumor !is OrderMessageEvent) return
        // An order is buyer + merchant + id: an id alone proves nothing about who is writing.
        // Two matches mean both parties used the same id: that message changes neither order.
        val order = rumor.orderKeysIn { it in amountsAsked }.singleOrNull() ?: return
        if (!rumor.isAuthorizedIn(order) || rumor.problems().isNotEmpty()) return

        when (rumor) {
            is PaymentRequestEvent -> rumor.paymentOptions().forEach { println("${it.mediumCode}: ${rumor.optionProblems(it)}") }

            is OrderStatusEvent -> println(rumor.status())

            is ShippingUpdateEvent -> println(rumor.tracking())

            // Against what the merchant asked, never the amount the buyer wrote.
            is PaymentReceiptEvent -> rumor.paymentProofs().forEach { println(rumor.proofProblems(it, amountsAsked.getValue(order))) }

            else -> println(rumor.content)
        }
    }

    fun multiRelay(
        client: NostrClient,
        myPubKey: String,
        listener: SubscriptionListener,
    ) {
        val filters =
            mapOf(
                RelayUrlNormalizer.normalize("wss://nos.lol") to
                    listOf(
                        Filter(kinds = listOf(1), limit = 50),
                    ),
                RelayUrlNormalizer.normalize("wss://relay.damus.io") to
                    listOf(
                        Filter(kinds = listOf(0, 3), authors = listOf(myPubKey)),
                    ),
            )

        client.subscribe("multi-relay-feed", filters, listener)
    }

    fun okHttp(scope: CoroutineScope) {
        val httpClient =
            OkHttpClient
                .Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

        val socketBuilder = BasicOkHttpWebSocket.Builder { url -> httpClient }
        val client = NostrClient(socketBuilder, scope)
    }

    fun fleet(scope: CoroutineScope) {
        val fleetHttpClient =
            OkHttpClient
                .Builder()
                .dispatcher(
                    Dispatcher().apply {
                        maxRequests = 4096
                        maxRequestsPerHost = 20
                    },
                ).dns(SurgeDns())
                .build()

        val fleetClient = NostrClient(BasicOkHttpWebSocket.Builder { fleetHttpClient }, scope)
    }

    suspend fun forgeries(
        httpClient: OkHttpClient,
        scope: CoroutineScope,
        event: Event,
        relaysThatSentIt: List<NormalizedRelayUrl>,
    ) {
        val decoder = CachingEventDecoder()
        // Your policy: each proven forgery, with the relay's counts in the window.
        decoder.onForgery = { forgery -> if (forgery.record.badSigs >= 5) stopUsing(forgery.relay) }
        val client = NostrClient(BasicOkHttpWebSocket.Builder { httpClient }, scope, decoder)

        // When the UI needs the event:
        if (!event.verify()) {
            decoder.reportForged(event) // the relay that sent the forged copy, or null
            for (relay in relaysThatSentIt) client.fetch(relay, Filter(ids = listOf(event.id))) { show(it) }
        }
    }

    fun knownEvents(
        decoder: CachingEventDecoder,
        appEvents: Map<String, Event>,
    ) {
        decoder.knownEvents = KnownEventLookup { id -> appEvents[id] }
        // decoder.reusedKnownCount: how many copies the app answered for
    }

    object FeedReader {
        fun main() =
            runBlocking {
                val httpClient = HttpClient(CIO) { install(WebSockets) }
                val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
                val client = NostrClient(KtorWebSocket.Builder(httpClient), scope)

                println("Connecting to relay...")

                client
                    .subscribeAsFlow(
                        relay = "wss://nos.lol",
                        filter = Filter(kinds = listOf(1), limit = 10),
                    ).take(1)
                    .collect { events ->
                        println("\n=== Latest ${events.size} text notes ===\n")
                        events.forEach { event ->
                            println("Author:  ${event.pubKey.take(16)}...")
                            println("Content: ${event.content.take(120)}")
                            println("---")
                        }
                    }

                client.disconnect()
                scope.cancel()
                httpClient.close()
            }
    }

    // Stand-ins for app code the CLIENT.md samples call.
    fun stopUsing(relay: NormalizedRelayUrl?) {}

    fun show(event: Event) {}
}
