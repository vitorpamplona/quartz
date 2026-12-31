# Building a Nostr Client with Quartz

This guide walks you through building a Nostr client using Quartz's `NostrClient` and [Ktor](https://ktor.io/) as the WebSocket transport layer. On JVM and Android you can skip the transport and use the bundled OkHttp one: `NostrClient(BasicOkHttpWebSocket.Builder { okHttpClient })` (`nip01Core.relay.sockets.okhttp`).

Using a coding agent (Claude Code, Codex, Cursor, …)? Install the [Quartz agent skill](agent-skill/README.md) so it reaches for Quartz's helpers instead of re-implementing them.

## Overview

Quartz provides a complete, transport-agnostic client engine:

| Component | Class | Role |
|-----------|-------|------|
| **NostrClient** | `com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient` | Manages relay connections, subscriptions, and event publishing |
| **WebsocketBuilder** | `com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder` | Factory interface for pluggable WebSocket transports |
| **Filter** | `com.vitorpamplona.quartz.nip01Core.relay.filters.Filter` | NIP-01 subscription filters |
| **KeyPair** | `com.vitorpamplona.quartz.nip01Core.crypto.KeyPair` | Schnorr key pair for signing events |
| **NostrSignerInternal** | `com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal` | Signs events with a local private key |

`NostrClient` doesn't know about HTTP or WebSockets. You provide a `WebsocketBuilder` that creates transport connections, and the client handles relay pooling, subscription management, reconnection, and event delivery.

## Quick Start

### 1. Add Dependencies

In your `build.gradle.kts`:

```kotlin build.gradle.kts
dependencies {
    // Ktor WebSocket client
    implementation("io.ktor:ktor-client-core:3.6.2")
    implementation("io.ktor:ktor-client-cio:3.6.2")
    implementation("io.ktor:ktor-client-websockets:3.6.2")

    // Quartz, served by Magpie: see the README's Install section for the settings plugin
    implementation("com.vitorpamplona.quartz:quartz:<version>")
}
```

### 2. Implement the Ktor WebSocket Transport

Quartz uses three interfaces for WebSocket connectivity (abridged: see `relay/sockets/` for the
optional members with defaults):

```kotlin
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
```

Here's a complete Ktor implementation:

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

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
```

### 3. Subscribe to Events (Flow API)

The simplest way to receive events — `subscribeAsFlow` returns a `Flow<List<Event>>` that accumulates events as they arrive:

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribeAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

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
```

### 4. Subscribe to Events (Callback API)

For more control, use the manual subscription API with `SubscriptionListener`:

```kotlin
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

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
```

A listener can also override `filtersForSync(relay, filters)`. The pool calls it each time it
writes the subscription's REQ on a connection (the first connection, a reconnect, the replay after
an AUTH) and sends what it returns instead, for that REQ only: that is how a long-lived
subscription resumes from where it got to. Derive the answer with `Filter.copy`.
`client.subscribe(relay, filters) { event -> … }` and `client.subscribe(filters = { … }) { … }`
return a `DynamicSubscription`, which answers it for you: after a reconnect it moves `since` to the
newest event it delivered (`CaughtUpResume`; two days earlier for a filter asking for gift wraps,
whose `created_at` NIP-59 backdates), so a reconnect doesn't download the relay's history again.
Its filter lambda runs only on `refresh()`; a reconnect re-sends what the last `refresh()` sent.

When a relay CLOSEs a subscription, the client doesn't send that REQ again on the same connection.
It does on the next reconnect, or after an AUTH, unless the relay has refused the same filters three
times running (`blocked:`, `restricted:`, `invalid:`, `unsupported:`, a non-timeout `error:`). A
`rate-limited:` CLOSED with a stated back-off is retried once it passes. The callback subscriptions
and `subscribeAsFlow` stay open through a CLOSED and come back with the next re-send.

A relay that refuses a REQ over one kind it doesn't serve (`kind not allowed: 30023`) is sent every
REQ after that without the kind. One that refuses a REQ for having too many filters gets a cap on
filters per REQ: the cap it states (`too many filters (max 20)`), or, when it only says there were
too many (strfry's `bad req: arr too big`), one guessed from the size of the refused REQ, never
under the largest REQ the relay has served, so it can be lower than the relay's real cap. A cap the
relay states up front counts too: its LIMITS message, or its NIP-11 `max_filters`, which the client
does not fetch itself, so pass it in with `client.applyRelayLimits(relay, maxFilters,
maxSubscriptions)`. Past the cap the pool merges a REQ's filters, and sends what merging cannot fit
as sibling REQs of the same subscription (ids `<subId>~1`, `~2`, …, at most four REQs, or a quarter
of the relay's `max_subscriptions`). Their events reach the subscription's listener, one `onEose`
comes once every part has ended, covering the filters of every part that loaded, a part's CLOSED
is held until then (`onClosed` only when the relay closed every part), and unsubscribing closes
them all. What the pool learned is readable with
`client.disallowedKinds(relay)` and `client.maxFilters(relay)`. The `forFilters` a listener's
`onEvent` and `onClosed` receive are the REQ as that relay was sent it, so a caller that
records which filters an EOSE covered (to ask only for what is newer next time) should leave
`disallowedKinds` out when it compares: they were never asked there. Every callback about one REQ
on one relay passes the same list, until another REQ goes out, so what a listener derives from it
can be kept by identity.

To read what one relay holds for a filter, once, use `client.fetchEvents(relay, filters)`, a
`Flow<Event>` that completes at the relay's EOSE, or `client.fetch(relay, filters) { event -> … }`,
which returns how many it handed over (`…client.accessories`). No subscription id, listener or
`unsubscribe`. Events come as the relay sent them, in order and with backpressure: not verified,
deduped or sorted (call `event.verify()` if it matters; an event sent twice arrives twice). A CLOSED
throws `SubscriptionClosedException` and an unreachable relay `RelayUnreachableException`, so an
empty, completed fetch means the relay had nothing. It is the same flow as `subscribeEvents`
below, ended at EOSE.

A service that tails relays for as long as it runs (an indexer, a mirror) should use
`client.subscribeEvents(relay, filters)`, or `subscribeEvents(mapOf(relay to filters, …))` for
several (`…client.accessories`), instead. It is a `Flow<Event>` with backpressure. Each filter
starts from its own `since`. After a reconnect it asks again from where its `ResumePolicy` says,
per relay; the default, `CaughtUpResume`, uses the newest event it delivered, and its
`resumeFrom(relay, filters)` is the point to persist and set as the filters' `since` after a
restart (`caughtUpAt(relay)` is the same point, whatever the filters; `caughtUpAtFlow(relay)`
emits it as it moves). A consumer that writes in batches uses `subscribeEventBatches` instead: a
`Flow<List<Event>>` whose resume point counts an event only once its batch has been processed, so
a restart doesn't skip what was waiting in the consumer's buffer. Caught
up with nothing (an EOSE that delivered no event), the point is the REQ's `since`, so a restart
after a quiet start doesn't skip what arrived while the service was down. `since` filters on `created_at`, so an event the relay stores during an outage with an
older `created_at` is not sent again: reconcile the gap (`negentropySync`) if every event matters.
Unlike the others, it ends on a CLOSED, with `SubscriptionClosedException` naming the relay: on a
healthy connection the next re-send may never come, and a tail that is silent until the socket
happens to drop is worse than one that stops. An `error:` or unprefixed CLOSED followed within 3 s
by the connection dropping is a relay going away (a restart, a deploy) and doesn't end it, unless that happens three
times running.

### 5. Publish Events

Create a key pair, sign an event, and publish it to relays:

```kotlin
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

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
```

Every event class has a `build(...)` like `TextNoteEvent.build`: it returns an unsigned template
for `signer.sign(...)`. Two kinds are the exception, because they must not be signed by the
user's own key:

- **Anonymous zap requests** (NIP-57): sign with `ZapRequestEvent.sign(template, signer)`, which
  picks a throwaway key for an anonymous request, or call `ZapRequestEvent.create(...)`.
- **Gift wraps** (NIP-59): use `GiftWrapEvent.create(...)`, which signs each wrap with a fresh
  key, or `NIP17Factory` to build whole NIP-17 messages. To open one, `unwrapAndUnsealOrNull`
  returns the rumor only when the wrap carries a seal (its author is the seal's signer), and
  `unwrapOrNull` returns the wrapped event as is (NIP-AC and ContextVM wrap signed events
  directly). Neither verifies the inner event's signature: check it yourself (`event.verify()`)
  before trusting its author, or skip it for an event you already hold verified.

When you re-publish a replaceable or addressable event (kind 0, 3, 10002, a 30000-range
record), stamp the new version `TimeUtils.nextCreatedAt(previous?.createdAt)`: now, or one
second past the version it replaces when that is not older. Relays keep the newer of two
versions and break a tie on the lowest id, so a replacement stamped at or before the stored one
is dropped without an error you would notice. A NIP-66 monitor editing its own kind-30166 record
uses `RelayDiscoveryEvent.edit(relay, current, owns) { … }`, which applies the same stamp and
keeps every tag `owns` does not claim.

For detailed per-relay results, use `publishAndConfirmDetailed`:

```kotlin
val results = client.publishAndConfirmDetailed(event, relayList)
results.forEach { (relay, success) ->
    println("  $relay: ${if (success) "accepted" else "rejected"}")
}
```

To publish many events to one relay (a backfill, a migration), use `publishStream`: it keeps a
bounded window of EVENTs awaiting their `OK` (512 events, 8 MiB of frames by default) and hands
each verdict to a callback as it lands, with one listener for the whole stream:

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishStream
import kotlinx.coroutines.flow.asFlow

val result =
    client.publishStream(relay, events.asFlow(), maxInFlight = 1024) { event, ok ->
        if (!ok.accepted) println("${event.id}: ${ok.message}")
    }
println("${result.answered} answered, ${result.unanswered} unanswered, stalled=${result.stalled}")
```

When the events are already JSON (an export file, store rows), `publishRawStream` takes
`EventWithJson(event, json)` items and sends each `json` verbatim instead of serializing the
parsed event again; `client.publishRaw(event, json, relays)` is the one-event form. The JSON
must be that event's own object (same id and signature): the relay verifies what it receives.

#### Rate limits

A relay may refuse an `EVENT` or a `REQ` as `rate-limited:` and say how long to back off, in
the optional trailing `params` of NIP-01's `OK` / `CLOSED` (milliseconds, e.g.
`["OK", id, false, "rate-limited: slow down", "1000"]`). `NostrClient` honors it: each relay
connection (`BasicRelayClient`) has a `RateLimitGate` that holds every command of the refused
type (`REQ`, `EVENT`, or `COUNT`) until the back-off passes, whoever sends it — new
subscriptions and publishes, a subscription's update after its `EOSE`, the replay after a
reconnect. The client hands the refused REQ or EVENT straight back, and the gate queues it
first. A held REQ goes out with its subscription's filters as they are when it is released, so
changing a subscription during a back-off sends one REQ, not a stale one and then the new one. Then the held commands go out one at a time: each one the relay answers without
throttling (`OK` true, `EOSE`, a `COUNT` result) releases the next at once, and one it refuses
again waits out its new back-off (plus a tenth). That drains a sliding window, which
states its whole period and then takes many, in one round trip per command, and a token bucket
at its refill rate. A `rate-limited:` refusal without a back-off is left parked until the next
reconnect or filter change. The pool keeps each relay's gate by URL, so a back-off outlives the
relay leaving the pool and being dialed again. A `RelayPool` built without a `scope` (or a
`BasicRelayClient` without a `RateLimitGate`) honors no back-off; `NostrClient` always passes
its own.

`publishAndCollectResults` waits for that retry when it fits inside the timeout; otherwise
the relay's refusal is reported with `PublishResult.retryAfterMs` set. `fetchAllPages` keeps
waiting on the same page while the pool re-sends it. A `SubscriptionListener` reads the raw
value by overriding the `onClosed` overload that takes `params` (forward the three-argument
one to it too), and `RetryAfter.parse(message, params)` turns it into milliseconds.

On the relay side, `RateLimitPolicy` refuses with exactly the wait a client's token bucket
needs: build one `RateLimiter` per command type once, and a `RateLimitPolicy(events, reqs)`
per connection around them. It counts per `RequestContext.clientAddress` (pass it to
`RelayServerBase.connect(sink, clientAddress)`), or per connection when there is none. A
custom policy can state a back-off itself with `PolicyResult.Rejected.rateLimited(message, retryAfterMs)`.

### 6. One-shot Reads (fetch, page, count)

Most code doesn't need a live subscription: it needs "the events matching this
filter" and then to move on. Quartz ships these as **suspending extension functions
on `INostrClient`** in `com.vitorpamplona.quartz.nip01Core.relay.client.accessories`.
Because they are extensions, they don't appear in `NostrClient`'s method completion —
import them by name:

```kotlin
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl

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
```

Things worth knowing:

- Every wait is an **idle window** (`idleTimeoutMs`), reset by real progress, never a
  wall-clock deadline: a relay streaming a large backlog is never cut off mid-delivery.
  It measures the relay's silence only: time your `onEvent` spends (a slow write, your
  own backpressure) does not count, so a stuck handler is not ended by it either.
  Wrap a call in `withTimeoutOrNull` when you need a hard bound.
- Only `PagedFetchResult.End.DRAINED` proves the relay has nothing more; the other
  endings (`IDLE`, `CLOSED`, `AUTH_REQUIRED`, …) say why the walk stopped, and
  `message` carries the relay's own words.
- `fetchAllPages(…, onPage = { page -> … })` reports every REQ of the walk once it ends
  (`PageReport`: what was asked, received, delivered, dropped as duplicate or not matching,
  elapsed time, ending and the relay's message), refusals the walk recovered from included.
- A relay that requires NIP-42 AUTH is waited on while a `RelayAuthenticator` attached
  to the client answers the challenge, instead of being reported as empty.
- There are more: `fetchAllWithHooks` (verify/store each event as it arrives, with
  per-relay results), multi-relay paging (`fetchAllPagesFromPool`), `countMerged`, and
  NIP-77 negentropy sync (`negentropySync`, `negentropySyncOrFetch`). The full catalog is
  the [accessories README](src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/accessories/README.md).

## How It Works

### Architecture

```
┌──────────────────────────────────────────────┐
│               Your Application               │
│                                              │
│   subscribeAsFlow() / subscribe() / publish()│
└─────────────────────┬────────────────────────┘
                      │
                      ▼
┌──────────────────────────────────────────────┐
│              NostrClient                     │
│                                              │
│   PoolRequests    (active subscriptions)      │
│   PoolCounts      (count queries)            │
│   PoolEventOutbox (pending publishes)        │
└─────────────────────┬────────────────────────┘
                      │
                      ▼
┌──────────────────────────────────────────────┐
│              RelayPool                       │
│                                              │
│   Manages BasicRelayClient per relay URL     │
│   Auto-connects/disconnects as needed        │
│   Tracks connected/available relay state     │
└─────────────────────┬────────────────────────┘
                      │
                      ▼
┌──────────────────────────────────────────────┐
│          BasicRelayClient (per relay)        │
│                                              │
│   Connection lifecycle + reconnection        │
│   NIP-01 message parsing                     │
│   Exponential backoff on failures            │
└─────────────────────┬────────────────────────┘
                      │
                      ▼
┌──────────────────────────────────────────────┐
│     WebsocketBuilder → WebSocket             │
│                                              │
│   KtorWebSocket (this guide)                 │
│   BasicOkHttpWebSocket (built-in for JVM)    │
└──────────────────────────────────────────────┘
```

### Connection Lifecycle

1. You call `subscribe()` or `publish()` with relay URLs
2. `NostrClient` tells `RelayPool` which relays are needed
3. `RelayPool` creates a `BasicRelayClient` for each new relay
4. `BasicRelayClient` uses `WebsocketBuilder` to create and open a `WebSocket`
5. On connection, all pending subscriptions and events are synced automatically
6. On disconnection, exponential backoff retries the connection
7. On reconnection, filters are re-sent and events re-delivered

A relay stays in the pool only while something wants it: an open subscription, a pending COUNT, or an EVENT still waiting for its `OK`. Once none is left it is dropped at the next pool update (a few hundred ms), which is right for an app that touches many relays briefly. A caller that talks to one relay in bursts, and would otherwise redial (and re-AUTH) between them, holds it with `client.keepConnected(url)`: the relay is dialed, kept, and redialed after it hangs up, until a matching `client.releaseConnection(url)`. Holds are counted, so two owners of one relay each release their own.

A relay whose NIP-11 document says `limitation.auth_required` sends its NIP-42 challenge on connecting, and what is sent before the answer is only refused. Tell the client which relays those are by setting `client.expectsAuthChallenge`, a predicate over the relay url, answered from the NIP-11 documents the app has cached: on them a new connection holds its REQs and EVENTs until the challenge arrives, for at most a few seconds. The default is no relay.

A filter that can match nothing, because one of its lists is empty (`Filter(ids = emptyList())`), is never sent: NIP-01 gives an empty list no matches, but relays differ on it. `subscribe` answers `onEose` at once for a relay left with no other filter, and `count` answers 0. `Filter.matchesNothing()` says whether a filter is one.

What happens to an EVENT is the relay's answer or the connection's fate. Any `OK`, true or false, is the relay's verdict and ends delivery to it (only `auth-required:` while an AUTH can still land, and a `rate-limited:` that states its back-off, keep the event pending). A connection that fails, while dialing or under an open socket, is not an answer: every event still owed to that relay stays in the outbox and is re-sent on the next connection. A relay that stays unreachable for two minutes is given up on for those events: the first failed connection past that limit drops it, and a connection that opens starts the clock over. Listeners hear `onEventGaveUp` (`publishStream` reports them as `DISCONNECTED`), so a publisher is not left waiting for an answer that cannot come, and the relay leaves the pool once nothing else wants it.

Why a connection ended is on the relay: inside `RelayConnectionListener.onDisconnected(relay)`, `relay.lastDisconnect` says who ended the session (`RELAY` with the close frame's code and reason, `CLIENT` with the reason passed to `relay.disconnect(reason)`, or `TRANSPORT` with the error), how long it was open, and the frames it sent (count, largest and last, in UTF-8 bytes). It is set before the callback runs and replaced by the next session's end; `relay.sentFrames` gives the same counts for the session still open. A custom `WebSocket` whose relay can end a session while its last messages still drain overrides `endedByPeer()`, so a `disconnect()` in that window is recorded as the relay's end, not ours.

`NostrClient` starts active by default and connects on demand — there's no need to call `client.connect()` at startup. That method only matters for resuming after a prior `disconnect()` (e.g., a user-toggled offline mode). Conversely, `client.disconnect()` is what you want when the app is going to background or being shut down: it tears down every socket and stops the auto-reconnect loop.

### Subscription Flow

```
client.subscribe("my-feed", filters, listener)
        │
        ▼
NostrClient stores filters in PoolRequests
        │
        ▼
RelayPool connects to needed relays
        │
        ▼
BasicRelayClient sends ["REQ", "my-feed", <filter>...]
        │
        ▼
Relay responds with:
  ["EVENT", "my-feed", <event>]  →  listener.onEvent(event, isLive=false)
  ["EVENT", "my-feed", <event>]  →  listener.onEvent(event, isLive=false)
  ["EOSE", "my-feed"]           →  listener.onEose(relay)
  ["EVENT", "my-feed", <event>]  →  listener.onEvent(event, isLive=true)   ← new events
```

### NIP-01 Commands

| Direction | Command | Description |
|-----------|---------|-------------|
| Client → Relay | `["REQ", subId, filter...]` | Open a subscription |
| Client → Relay | `["CLOSE", subId]` | Close a subscription |
| Client → Relay | `["EVENT", event]` | Publish an event |
| Relay → Client | `["EVENT", subId, event]` | Deliver a matching event |
| Relay → Client | `["EOSE", subId]` | End of stored events |
| Relay → Client | `["OK", eventId, success, message]` | Publish acknowledgement |
| Relay → Client | `["NOTICE", message]` | Relay notice |

### JSON

Quartz's JSON is the same code on every target, behind `OptimizedJsonMapper` (and the event id
behind `EventHasher`). Kite (`nip01Core.kite`), Quartz's own reader and writer for Nostr JSON,
handles events, relay messages, client commands, filters, tags, rumors, event templates and the
NIP-46 and NIP-55 signer messages. Everything else (NIP-47, CLINK, …) goes through
kotlinx.serialization. There is nothing to configure, and Quartz no longer depends on Jackson.

## Filters

Filters define what events a subscription matches. All fields are optional — omitted fields match everything.

```kotlin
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
```

### Filter Parameters

| Parameter | Type | Description |
|-----------|------|-------------|
| `ids` | `List<HexKey>?` | Match specific event IDs (64-char hex) |
| `authors` | `List<HexKey>?` | Match specific author pubkeys (64-char hex) |
| `kinds` | `List<Int>?` | Match event kinds (0=metadata, 1=text note, 3=contacts, etc.) |
| `tags` | `Map<String, List<String>>?` | Match events with any of the listed tag values |
| `since` | `Long?` | Events with `created_at` >= this Unix timestamp |
| `until` | `Long?` | Events with `created_at` <= this Unix timestamp |
| `limit` | `Int?` | Maximum number of events to return |
| `search` | `String?` | Full-text search (NIP-50) |

## Key Management

```kotlin
// Generate a new random key pair
val keyPair = KeyPair()

// Import an existing private key (32 bytes)
val imported = KeyPair(privKey = "your-64-char-hex-private-key".hexToByteArray())

// Read-only (public key only, cannot sign)
val readOnly = KeyPair(pubKey = "your-64-char-hex-public-key".hexToByteArray())

// Create a signer for signing events
val signer = NostrSignerInternal(keyPair)
```

A NIP-46 bunker (`NostrSignerRemote`) must answer `sign` with a validly signed event under the
user's key and of the requested kind; anything else fails `sign` with an `IllegalStateException`
("Failed to verify event"). The rest is not pinned to the template, so a bunker that adds a tag
or moves `created_at` before signing (some NDK-based ones do) still works. The user's key from
`get_public_key` is compared ignoring case.

A signer on the same computer speaks NIP-5F over a Unix socket (JVM: `UnixSocketConnector`).
`getPublicKey` is the login: the signer asks the user to pick an account, and may hand back a
`secret` that identifies this program on its next run.

```kotlin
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
```

To find out whether a signer is running before offering that login, `UnixSocketConnector().probe()`
returns the signer's hello (its `name` and `supportedMethods`) or null when none answers. It reads
the hello and hangs up, so it asks the user nothing and is cheap enough to poll from a login screen.

The signer side is `Nip5fSignerServer` over a `UnixSocketListener`, with the app's decisions
(which account, when to ask) in a `Nip5fSignerHost`. `UnixSocketListener.bind` refuses to take
over a socket another signer listens on (`Nip5fSocketInUseException`).

In a browser (js and wasmJs), a NIP-07 extension signs through `WindowNostrBridge`, its
`window.nostr`:

```kotlin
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
```

NIP-07 requests don't name an account, so `NostrSignerNip07` checks the answers: a signed event must
be valid, by `pubKey` and exactly the template asked for, and an encryption is only returned while
the extension is still on that account (one more `getPublicKey`). When the user switched accounts,
the `CouldNotPerformException` has a `Nip07Exception.AccountChanged` as its cause. NIP-04 and NIP-44
are optional in NIP-07: `bridge.supports(Nip07Method.NIP44_ENCRYPT)` says whether they are there, and
without them the call fails with `UnsupportedMethodException`. A prompt left open fails with
`TimedOutException` after two minutes. Private zaps can be read, not sent.

## Event Kinds

Common event kinds you'll work with:

| Kind | NIP | Class | Description |
|------|-----|-------|-------------|
| 0 | NIP-01 | `MetadataEvent` | User metadata (name, picture, about) |
| 1 | NIP-01 | `TextNoteEvent` | Text note (short post) |
| 3 | NIP-02 | `ContactListEvent` | Contact list / follow list |
| 4 | NIP-04 | `EncryptedDmEvent` | Encrypted direct message |
| 7 | NIP-25 | `ReactionEvent` | Reaction (like, emoji) |
| 30023 | NIP-23 | `LongFormContentEvent` | Long-form content (articles) |

## Open Markets Orders

Listings (30402), collections, shipping options and reviews are public events in
`nip99Classifieds/`. Orders are not: they are unsigned kind-16 and kind-17 rumors inside NIP-17 gift
wraps, and only an unsigned one with the order tags parses as an `OrderMessageEvent`.

```kotlin
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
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
```

Offer to pay only an option with no `optionProblems`, and pay it only once the user approves;
`NOT_CHECKABLE` means Quartz could not tell. Unsealing throws when an order's `pubkey` is not the
seal's. Refuse a new order when you already know its `orderKey()?.swapped()`: the same id both ways
would make later messages ambiguous.

A receipt and its preimage say what the buyer claims: a merchant still checks their own wallet or
mint. A payment request's `expiration` is its own deadline, not NIP-40 cleanup, so keep the
message in the order's history after it passes.

What was here before and answers differently now:

- `LnInvoiceUtil.parseDetails` keeps the first description and the first expiry of an invoice that
  repeats either, as lnd does, instead of the last, and answers null for one over 7089 characters.
- `ClassifiedsEvent.image()` and `images()` follow the seller's sort order when the `image` tags have
  one, instead of the order of the tags.
- `ProductReviewEvent.build` throws `IllegalArgumentException` for a product that is not a kind-30402
  address with a `d` and a lower-case key, and a review whose `d` names such a product has no
  `product()` or `merchant()`: nobody could find it under the listing.

An invoice with more than one payment hash can be shown (`parseDetails`) but is not payable:
`parseInvoice` answers null and the payment checks say `INVALID_INVOICE`, because a receipt could be
checked against another hash than the one the wallet paid.

`AppDefinitionEvent.linkTo` opens a listing in the merchant's own shop (NIP-89). It refuses schemes
that run code, install, call, write or open files and settings; pass a predicate to allow only
those your app opens: `linkTo(address, PlatformType.IOS) { it == "https" }`.

## Multi-Relay Subscriptions

Subscribe to different filters on different relays:

```kotlin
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
```

## Using OkHttp Instead of Ktor

Quartz ships with a built-in OkHttp WebSocket implementation for JVM/Android:

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import okhttp3.OkHttpClient

val httpClient =
    OkHttpClient
        .Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

val socketBuilder = BasicOkHttpWebSocket.Builder { url -> httpClient }
val client = NostrClient(socketBuilder, scope)
```

### Holding many relays at once

An open OkHttp websocket holds one `Dispatcher` slot, and one thread, until it closes. With the
default `maxRequests` of 64, every relay past the 64th waits in OkHttp's queue with no error, so size
it above the most sockets you hold at once. Resolve through `SurgeDns`: it caches answers, so a
reconnect resolves nothing, and its default `BoundedDns` asks at most 64 names at once, because a
resolver handed one lookup per relay in the same instant drops a share of them.

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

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
```

On JDK 21 or newer (not Android), `Dispatcher(Executors.newVirtualThreadPerTaskExecutor())` keeps
each socket's thread from being a platform thread that the dialing caller has to start.

### Duplicates across relays, and forged copies

The same event arrives once per relay and per subscription. `CachingEventDecoder` parses it once
and hands every later copy the event it already parsed, so duplicates skip the parse. It is
optimistic: the first copy wins unverified, as nearly every duplicate is genuine. When your lazy
`event.verify()` fails on an event it handed out, report it. The decoder stops handing that copy
out and verifies every later copy of the id until one passes: ask the relays for the id again and
the genuine copy comes through. That valid copy also proves the relays that sent bad copies
altered them, and they are charged. A relay whose charges in the last hour or two pass
`verifyOnArrival` (by default 2 bad signatures, or 20 bad ids, which are usually a relay
re-encoding some events rather than malice) has its new events verified on arrival, before they
can win the dedup:

```kotlin
val decoder = CachingEventDecoder()
// Your policy: each proven forgery, with the relay's counts in the window.
decoder.onForgery = { forgery -> if (forgery.record.badSigs >= 5) stopUsing(forgery.relay) }
val client = NostrClient(BasicOkHttpWebSocket.Builder { httpClient }, scope, decoder)

// When the UI needs the event:
if (!event.verify()) {
    decoder.reportForged(event) // the relay that sent the forged copy, or null
    for (relay in relaysThatSentIt) client.fetch(relay, Filter(ids = listOf(event.id))) { show(it) }
}
```

`record(relay)`, `suspectRelays()` and `forgive(relay)` read and clear a relay's record.

The decoder remembers only the last `2 * capacity` ids (16,384 by default), so a duplicate that
arrives after its id aged out is parsed again. If the app keeps its own cache of the events it
received, let the decoder ask it with `knownEvents`. A frame whose id the decoder doesn't have
is then answered from the app's cache, if the app holds it, instead of being parsed. The lookup
runs on every relay's delivery thread, so it must be thread-safe and fast (a map lookup, never
I/O). It is never asked for an id under scrutiny, so a forged copy the app still holds is never
handed out again.

```kotlin
decoder.knownEvents = KnownEventLookup { id -> appEvents[id] }
// decoder.reusedKnownCount: how many copies the app answered for
```

## Full Example: Simple Feed Reader

```kotlin
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribeAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking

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
```

## Key Source Files

All client infrastructure lives in the `quartz` module:

```
quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/
├── relay/client/
│   ├── NostrClient.kt               # Main client (manages relay pool + subscriptions)
│   ├── INostrClient.kt              # Client interface
│   ├── reqs/
│   │   ├── SubscriptionListener.kt   # Callback interface for subscriptions
│   │   └── NostrClientSubscribeAsFlowExt.kt  # Flow-based subscription API
│   └── accessories/
│       ├── NostrClientPublishExt.kt  # publishAndConfirm / publishAndConfirmDetailed
│       └── NostrClientPublishStreamExt.kt  # publishStream / publishRawStream: a windowed bulk publish to one relay
├── relay/normalizer/
│   ├── RelayUrlNormalizer.kt        # Repairs and canonicalizes relay urls (use it, not the NormalizedRelayUrl constructor)
│   └── RelayUrlInterner.kt          # One shared NormalizedRelayUrl per relay, held weakly
├── relay/sockets/
│   ├── WebSocket.kt                  # Transport interface
│   ├── WebSocketListener.kt         # Transport callback interface
│   └── WebsocketBuilder.kt          # Transport factory interface
├── relay/filters/
│   └── Filter.kt                    # NIP-01 subscription filters
├── crypto/
│   ├── KeyPair.kt                   # Schnorr key pair
│   └── Nip01Crypto.kt              # Low-level crypto operations
└── signers/
    ├── NostrSigner.kt               # Abstract signer
    └── NostrSignerInternal.kt       # Signs with local private key
```
