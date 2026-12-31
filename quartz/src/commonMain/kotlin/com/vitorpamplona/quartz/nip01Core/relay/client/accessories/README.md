# `INostrClient` accessories

One-shot / high-level relay operations, written as **extension functions** on
`INostrClient`. They live here (and in `../reqs/`) rather than on the client class,
so they don't show up under "usages of `NostrClient`" or in method completion — you
only find them by knowing this package exists.

**Before writing a new subscribe / REQ / publish loop, look here first.** Most of what
a caller needs (fetch a set, fetch one, page past the relay cap, publish-and-confirm,
count, negentropy sync/reconcile) already exists.

Import as `com.vitorpamplona.quartz.nip01Core.relay.client.accessories.<name>` (or
`...client.reqs.<name>` for the flow/subscribe helpers).

## Timeout convention

Every wait in this package is an **idle window measured from the relay's most recent
progress**, never a wall-clock deadline: real progress resets it, so an actively
streaming relay is never cut off mid-delivery — the operation only gives up after a
full window of silence. The shared primitives are in `IdleWatchdog.kt` (`IdleClock` +
`receiveWithinIdle`); use them in a new accessory.

**The relay's silence, not the caller's.** Time spent in the caller's handler, or in
a hand-off that suspends on the caller's backpressure, is not the relay going quiet:
run it under `IdleClock.holding { … }`, which stops the clock (counted, so concurrent
workers on one clock may overlap) and bumps it on the way out. A walk that timed its
handler ended pages under a mirror whose ingest queue was full, and re-downloaded
them; a reconcile that timed its hand-off failed as "relay went silent". The caller
bounds a stuck handler itself, with `withTimeoutOrNull`.

**The parameter is named `idleTimeoutMs`, never `timeoutMs`** — the name is the
contract, so a caller can't mistake it for a deadline. The sole exception is
`publishAndConfirm`'s `timeoutInSeconds`, which genuinely *is* a fixed window (see
below); the differing name is the tell.

**Progress, not merely traffic.** A message that tells us nothing new — a relay
re-CLOSEing after we already recorded it as done, a duplicate COUNT — must not
restart the window, or a flapping relay keeps the call alive indefinitely. This is
the rule the negentropy watchdog already applies to `NOTICE`/`CLOSED` chatter, and
it is what makes `fetchFirst` and multi-relay `count` self-bounding: at most one
window per relay.

**No accessory takes a wall-clock ceiling parameter.** A hard bound composes at the
call site — `withTimeoutOrNull(ms) { fetchFirst(...) }` — so duplicating it in every
signature buys nothing. Prefer the idle window inside (the caller cannot implement
it; it needs the message stream) and the wall clock outside. Two consequences worth
knowing:

- `fetchAllPages` has no ceiling and could not usefully have one. A per-page cap
  bounds a *page*, not the call: the loop reacts to a page ending by advancing the
  cursor and issuing the next `REQ`, so an endless trickle is just re-paged (a
  400 ms cap measured 8 `REQ`s and no return). It also makes truncation unsafe —
  cutting a page mid-stream advances `until` to the oldest event received *so far*,
  which only preserves the set if the relay streams strictly newest-first, which
  NIP-01 recommends but does not require. Bound a paged download with the filter's
  `limit`, or by cancelling.
- `fetchAll` / `fetchAllWithHooks` used to carry a `maxTotalMs` ceiling; it was
  removed. It could not tell a relay legitimately streaming a large backlog from a
  never-terminal trickle — both look like steady arrival — so in practice it cut
  healthy fetches at a fixed multiple of the idle window. These are suspending
  functions: a caller that wants a hard deadline wraps the call.

  Two things that ceiling was quietly providing had to be replaced deliberately.
  First, **the drain loop must observe cancellation**: its `tryReceive` fast path
  has no suspension point, and a suspend hook that returns without suspending is
  not a cancellation check either, so a relay feeding faster than we drain used to
  spin there forever — the cap's per-iteration `capChannel.tryReceive()` was the
  only escape. An explicit `ensureActive()` now plays that role (as it already did
  per-page in `fetchAllPages`), and `FetchAllCancellationTest` pins it. Second,
  **cancelling discards more than the cap did**: the cap returned the events
  collected so far and its terminal-reason maps on its way out, whereas
  cancellation unwinds the stack — cleanup still runs, but the whole
  `FetchAllResult` is lost. Accumulate inside `onEvent` when the partial results
  matter.

The write side is its own case: `publishAndConfirm`'s `timeoutInSeconds` is a fixed
window to collect the `OK`s — a bounded confirmation round-trip, not a stream.

## NIP-42: an auth-gated relay is not an empty relay

A relay that gates reads answers your `REQ` with `CLOSED auth-required:` — *before*
it will ever send an event. Treat that as terminal and the fetch returns empty while
the NIP-42 responder on the same client is still signing the challenge on the same
socket — the events then arrive at a caller that returned milliseconds ago. Measured
against a relay that really gates reads, `fetchAll` gave up in 18 ms and reported
nothing for a relay holding five matching events.

Every read accessory therefore takes **`pendingOnAuthRequired`**, defaulting to
`hasAuthResponder()` — *whether this client has a NIP-42 responder attached at all*,
not a constant. That is the fact the answer turns on: waiting is right when something
will answer the challenge and dead time when nothing will. Attach a
`RelayAuthenticator` (it registers itself) and auth-gated relays start reading for
what they hold; attach none and nothing changes.

**The wait is bounded by the AUTH, not by the idle window.** `awaitAuthOutcome`
resolves in two stages: a short `authGraceMs` for a responder to *pick the challenge
up*, then a settle wait for it to finish — generous, because a NIP-55 or NIP-46 signer
is holding a prompt in front of a human and cutting that off would fail an AUTH the
user is approving, but bounded by the caller's own `idleTimeoutMs`. That yields the
guarantee that makes the derived default safe: **an auth-gated relay costs at most what
a silent relay already cost.** A challenge nobody picks up ends in the grace; one the
relay rejects ends on the `OK false`; only a prompt nobody ever answers reaches the
window.

**An unsatisfied wall is visible, and it is not a dead relay.** It gets its own
terminal reason (`auth-refused:<msg>` — read it with `FetchAllResult.authRefused`),
its own `PagedFetchResult.End.AUTH_REQUIRED`, and its own
`DrainFailure.AUTH_REQUIRED`, which reports `dropFromRouting = false`: the relay
answered, and serves the same query to a connection carrying an identity it accepts.
Test `dropFromRouting` rather than comparing to `DEAD`, so a reader written today
survives the enum growing. An absent `doneReasons` entry still means only one thing —
nobody told us (the relay is in `stalled`) — and never "auth-gated".

**AUTH is per-connection, so do not write a retry loop.** Once a socket has
authenticated, later `REQ`s on it are simply served (`aSecondFetchOnAnAuthenticated…`
pins this). The accessories already wait for the first challenge to resolve, so
"retry after `hasFinishedAuthentication`" is work with nothing left to do.

## One-shot reads (subscribe → collect → return)

| Function | File | Use when |
| --- | --- | --- |
| `fetchAll(relay, filter, idleTimeoutMs)` | `NostrClientFetchAllExt` | Get every event matching a filter in one REQ, deduped by id, until EOSE or a full idle window of silence. **No verify, no store** — just the events. Takes `pendingOnAuthRequired` (see NIP-42 above). |
| `fetchFirst(relay, filter, idleTimeoutMs)` | `NostrClientFetchFirstExt` | Get the first matching event and stop (returns `null` on none/timeout — or on an auth wall it could not get over; see NIP-42 above). |
| `fetchAllPages(relay, filters, idleTimeoutMs)` | `NostrClientFetchAllPagesExt` | Fully retrieve a result set larger than the relay's per-REQ cap (strfry `limit`, ~500) by walking a `created_at` cursor. Bound it with the filter's `limit`. Reports **why** the walk stopped via `PagedFetchResult.End` — only `DRAINED` proves absence — and, for a refusal, the relay's own `PagedFetchResult.message`. The filter's `limit` caps the walk: each `REQ` asks for what is still missing, and a relay that refuses a large `limit` (`limit too high: N (max 500)`) is re-asked at the cap it states (or at half) and paged at that; pass `pageSize` only when the cap is already known (NIP-11 `max_limit`). Several filters are walked one after another, each on its own cursor (one shared cursor skipped a dense filter's middle), and an event two filters match is delivered once. Pages keep the relay connected end to end (each page's subscription opens before the previous one closes). A throttling relay (shrinking pages, then an empty page or a CLOSED that says so) is re-asked per `PageRetryBackoff`, and one that keeps trickling short pages is paced. `onPage` hears every REQ once it ends (`PageReport`: the filters asked, events received / delivered / duplicated / not matching / above `until`, elapsed ms, how it ended and the relay's words, re-asks included), for profiling a relay or explaining an empty walk without a page loop or socket listener of your own. A walk that ends on a refusal already carries its text in `PagedFetchResult.message`; a refusal the walk recovered from is only in that page's `PageReport.message`. `streamAllPagesFromPoolWithHooks` streams many relays at once with backpressure: a slow consumer holds the walks back instead of buffering them. |
| `fetchAllPagesResuming(relay, filters, ...)` | `NostrClientFetchAllPagesResumingExt` | `fetchAllPages` that outlives its connection: a walk ended by a dropped socket or a silent page, after it delivered something, is asked again from that filter's oldest delivered `created_at` after a `PageRetryBackoff.RESUME` wait (each filter on its own cursor; a socket dropped before the first event earns one re-ask), and a walk of `CONFIRM_AFTER_PAGES` or more ending on an empty page is confirmed once from its cursor. The pool walks below take it with `resumeBackoff`. For exports of a relay's whole history. |
| `fetchAllPagesFromPool(filters, ...)` | `NostrClientFetchAllPagesPoolExt` | Same paging, across several relays at once. No cross-relay dedup — the `WithHooks` variant below dedups. `onRelayResult` hands back each relay's `PagedFetchResult`. |
| `fetchAllWithHooks(filters, ...)` | `NostrClientFetchAllWithHooksExt` | `fetchAll` with a suspending per-`(relay, event)` accept hook (verify+store as events arrive), returning a `FetchAllResult` — events plus per-relay terminal reasons, the stalled set, and derived `dead` / `anyRelayServed` / `authRefused` views. Also keeps a relay pending on an `auth-required` CLOSED, bounded by the AUTH's own outcome (NIP-42, above). |
| `fetchAllPagesFromPoolWithHooks(filters, ...)` | `NostrClientFetchAllWithHooksExt` | `fetchAllPagesFromPool` with the same suspending accept hook, run single-threaded in one consumer; deduped across relays by `SeenIds` before the hook. |
| `streamAllPagesFromPoolWithHooks(filters, ...)` | `NostrClientFetchAllWithHooksExt` | The same, without the result list: memory is the dedup ids, events reach the hook in arrival order. For walks too large to hold. |
| `withContext(PageInterval(500.milliseconds)) { … }` | `PageInterval` | A pause between two pages of the same relay, for any of the paged walks above. Not counted against the idle timeout. |

## Streaming (`Flow`)

| Function | File | Use when |
| --- | --- | --- |
| `fetchAsFlow(relay, filter)` | `../reqs/NostrClientFetchAsFlowExt` | Emit the accumulating list on each arrival; completes on EOSE. One-shot query as a flow. |
| `subscribeAsFlow(relay, filter)` | `../reqs/NostrClientSubscribeAsFlowExt` | Live subscription as a flow of the accumulated list, for a screen (stays open past EOSE). After a reconnect it resumes from the newest event it delivered (`CaughtUpResume`); a CLOSED doesn't end it, and the client sends the REQ again on the next reconnect or AUTH. |
| `fetchEvents(relay, filters)`, `fetch(relay, filters) { event -> }` | `NostrClientFetchEventsExt` | What one relay holds for the filters, once: a `Flow<Event>` (or a callback returning the count) that completes at EOSE. One REQ, no subscription to manage; events as the relay sent them, in order, with backpressure, and not verified, deduped or sorted. The same flow as `subscribeEvents` (and the same CLOSED/AUTH/rate-limit handling), ended at EOSE; a CLOSED throws `SubscriptionClosedException`, an unreachable relay `RelayUnreachableException`. |
| `subscribeEvents(relay, filters, resume)`, `subscribeEvents(filters: Map<relay, filters>, resume)` | `NostrClientSubscribeEventsExt`, `../reqs/ResumePolicy` | The live tail of one relay or several for a long-running consumer (indexer, mirror): one `Flow<Event>` of the stored matches, then each new one, with backpressure (a slow collector holds the subscription up, it never drops; a collector that stops never stalls the connection). Each filter starts from its own `since`. Each time the client re-sends the REQ (a reconnect, the replay after an AUTH) the pool asks the subscription for its filters (`SubscriptionListener.filtersForSync`), and a `ResumePolicy` names, per relay, the `since` to resume from; the default `CaughtUpResume` uses the newest `created_at` handed over (stored events counted at EOSE; capped at the device clock) (two days earlier for a filter asking for gift wraps, whose `created_at` NIP-59 backdates), only while the filters are the ones that were caught up, and its `resumeFrom(relay, filters)` is what to persist for a restart. It resumes by `created_at`, so an event the relay stores during an outage with an older `created_at`, or past the relay's cap on stored results, is not re-sent: reconcile with `negentropySync` if every event matters. A CLOSED completes the flow with `SubscriptionClosedException` naming the relay (one relay's CLOSED ends the whole flow; collect one flow per relay to keep them independent): the client wouldn't send that REQ again until the next reconnect or AUTH, and not at all once the relay has refused the same filters three times. An `error:` or unprefixed CLOSED followed within 3 s by the connection dropping (a relay going away: nostream CLOSEs every subscription with `error: relay shutting down` on restart) doesn't end it, unless that happens three times running; a `rate-limited:` CLOSED with a back-off doesn't end it either, and an `auth-required:` one first waits on the AUTH's verdict (`awaitAuthOutcome`: at once with no responder attached, and at most `authSettleMs` for a signer someone is approving), and the flow carries on if the client got in. `subscribeAsFlow` instead accumulates a list for a screen. |
| `subscribeEventBatches(relay, filters, resume, authSettleMs, maxBatch, maxPending)` and its multi-relay form | `NostrClientSubscribeEventBatchesExt` | `subscribeEvents` for a consumer that writes in batches and saves where it got to: the same tail, reconnects and CLOSED rules, as a `Flow<List<Event>>` of up to `maxBatch` events (whatever arrived while the previous batch was processed). The `ResumePolicy` hears an event, and an EOSE, only once its batch has been processed (`emit` returned), so a reconnect, and a restart that saved `CaughtUpResume.caughtUpAt`, ask again for what was still waiting. At most `maxPending` events wait; past that the relay's delivery waits too. A `buffer()` after it undoes the processed point. |
| `subscribe(subId, filters, listener)`, `subscribe(relay, filters) { }`, `subscribe(filters = { … }) { }` | `../reqs/SubscriptionListener`, `../reqs/DynamicSubscription` | Raw live subscription with a `SubscriptionListener`, the lowest-level primitive the above build on; its `filtersForSync` names the filters to write each time the pool (re)sends the REQ on a connection. The callback forms return a `DynamicSubscription` (`StaticSubscription` is deprecated): its filter lambda runs only on `refresh()` and, after a reconnect, it resumes from the newest event it delivered (`resume = null` to re-send the filters as given). A CLOSED doesn't end it: the client sends the REQ again on the next reconnect or AUTH. |

## Publish

| Function | File | Use when |
| --- | --- | --- |
| `publishAndConfirm(event, relays, timeout)` | `NostrClientPublishExt` | Send an EVENT and wait for `OK`; returns whether any relay accepted it. |
| `publishAndConfirmDetailed(event, relays, timeout)` | `NostrClientPublishExt` | Same, but returns the per-relay accepted/rejected map. |
| `publishAndCollectResults(event, relays, timeout)` | `NostrClientPublishExt` | Per-relay `PublishResult` with the relay's reason. A relay that refuses our AUTH `blocked:` (a banned key) answers with that at once. |
| `publishAwaitingOkThroughAuth(event, relays, timeout, warmUp)` | `NostrClientPublishThroughAuthExt` | Publish across a NIP-42 challenge and keep the relay's **real** OK: the one to the pool's post-AUTH re-send, which a publish-again-after-AUTH loop misses (it gets `duplicate:`). Use it when the OK carries data (a Buzz DM command's channel id) or the caller needs one verdict through AUTH. Holds each relay's socket (`keepConnected`) until it returns, so the retry and a late OK use the authenticated socket. |
| `awaitAuthenticated(relays, timeoutMs, challengeWaitMs)` | `NostrClientAwaitAuthenticatedExt` | Connect and log in (NIP-42) before the first REQ, for a relay that serves a stranger less without saying so. Returns a `PreAuthResult` per relay; hold the relays with `keepConnected` or the login goes with the socket. |
| `publishStream(relay, events, maxInFlight, idleTimeoutMs, onResult)` | `NostrClientPublishStreamExt` | Bulk publish of a `Flow<Event>` to one relay with a bounded window of unanswered EVENTs; each verdict reaches `onResult` as its OK lands. One listener for the whole stream, so millions of events cost a map lookup per OK. Its wait is an idle window over the relay's answers, not a deadline. |
| `publishRawStream(relay, events, maxInFlight, idleTimeoutMs, onResult)` | `NostrClientPublishStreamExt` | `publishStream` for `EventWithJson` items: each event's JSON as read (an export line) goes on the wire verbatim, through `INostrClient.publishRaw`, and the byte window counts it exactly. |

## Count (NIP-45)

| Function | File | Use when |
| --- | --- | --- |
| `count(relay, filter, idleTimeoutMs)` | `NostrClientCountExt` | NIP-45 `COUNT` against one relay (`null` on timeout / no support / an auth wall it could not get over). A COUNT is NIP-42-gated exactly like a REQ. |
| `countMerged(relays, filter, ...)` | `NostrClientCountExt` | Merged count across relays. |
| `countDetailed(filters, idleTimeoutMs)` | `NostrClientCountExt` | Per-relay counts plus why each other relay gave none (`CountFailure`: closed, notice, AUTH refused, not reached, silent). |

## Negentropy (NIP-77)

| Function | File | Use when |
| --- | --- | --- |
| `negentropySync(relay, filter, ...)` | `NostrClientNegentropySyncExt` | Download everything a relay holds for a filter, diffing against `localEntries` and by-id downloading only the diff. Throws `NegentropySyncException` if the relay can't reconcile (no fallback); its `failure` says why, typed (`DISCONNECTED`, `CONNECT_TIMEOUT`, `SILENT`, `REFUSED`, …), with the socket's `disconnect` (the relay's close code, our own close, or the transport error), the frames it had `sent` (also when the socket stayed up), and the `rounds` completed. A relay that reconciles only its newest N events without saying so is caught by one `REQ` below what the pass reached, and walked back pass by pass. `onHaveIds` hands back what we hold and the relay lacks, each once the relay's reconcile covers it. |
| `fetchByIds(relay, ids, idleTimeoutMs, reconciledFrom, pace)` | `NostrClientFetchByIdsExt` | The by-id download under the syncs. Re-asks the ids a relay that caps every `REQ` left out, carries the reconciled filter's kinds for a relay that refuses bare ids, answers a relay that asks for a login (`auth-required:`, the same in its own words, or an `EOSE` with NIP-67's `auth` hint), and re-asks a batch the relay dropped, closed or left unanswered. A batch that stays unanswered comes back short here; the syncs download the rest, then fail on it (`DOWNLOADS_FAILED`). One `DownloadPace` per sync stops its batches overlapping after a drop, a refusal or a silence and gives up after repeated failed rounds, or several batches in a row unanswered. |
| `negentropySyncOrFetch(relay, filter, ...)` | `NostrClientNegentropySyncExt` | Same, but transparently falls back to `fetchAllPages` when the relay can't reconcile. The "just get the events" combinator. |
| `negentropySyncEvents` / `negentropySyncOrFetchEvents` | `NostrClientNegentropySyncEventsExt` | The two above as a `Flow<Event>`. Its buffer is unbounded: a collector slower than the relays holds the difference in memory. |
| `negentropyReconcile(relay, filter, localEntries, onNeedIds, onHaveIds)` | `NostrClientNegentropySyncExt` | **Pure diff, no I/O** — streams the two directions (`need` = relay has & we lack; `have` = we have & relay lacks) to callbacks. Compose your own download/upload on top. |
| `negentropyReconcileIds(relay, filter, localEntries)` | `NostrClientNegentropySyncExt` | Same diff, materialized into `needIds` / `haveIds` lists (small sets only). |
| `negentropySettleDeletions(relay, filter, store, sendUp, applyDown)` | `NostrClientNegentropyDeletionSettleExt` | Second pass of a two-pass sync: after a content sync settles, re-reconcile and resolve only the residual — send our covering deletions up (`sendUp`) and/or apply the relay's kind-5 down (`applyDown`), looping until stable. Cost is O(residual), not O(db). Pairs with `IEventStore.deletionsCovering`. |

The `localEntries` list overloads hold every matching id for the whole sync. A caller backed
by a store passes a `NegentropyLocalIndex` instead: `NegentropyLocalIndex.of(store)` answers
each window from the `IEventStore` (`count` + `snapshotIdsForNegentropy`), so memory is one
window's ids; `NegentropyLocalIndex.of(entries)` is the in-memory form. Wrap either for metering.

With a `targetWindow`, the engine splits a window before asking for it when the index counts more
than the target in it, but the count is our side's alone: an empty or small side (a first sync, a
mirror rebuilt from nothing) sends the relay its whole matched set as one `NEG-OPEN`. Wrap the
index in `.withRelayCount(client, relay)` to split on the relay's NIP-45 `COUNT` as well, for one
`COUNT` per window counted.

Where it splits is the index's call too: an index that knows where its events are implements
`cutsFor(window, pieces)` and the engine cuts at its count quantiles, so every piece holds about the
same number of our events. Without it (`NegentropyLocalIndex.of(store)`), the engine cuts equal
spans of time, which puts most pieces where nothing is when a set is dense (a NIP-85 provider's
run, signed within a few seconds): each empty piece is still a `NEG-OPEN`. The in-memory indexes
(`of(entries)`, `TrustNetworkIds.negentropyIndex()`) implement it.

To keep a store in sync with relays (both directions, deletions, page fallback), use
`NegentropyStoreSync(client, store, Config(...)).sync(filtersByRelay)` or `.syncGroup(relay,
filter)` instead of composing the above. For pushing a store upstream: `shareSnapshots` takes
one id snapshot per filter for every relay (or pass one to `syncGroup(relay, filter,
localEntries)`), `uploadAfterReconcile` uploads only after the NIP-77 session closes, and
`uploadWindow` + `uploadDeadlineMs` stream uploads through `publishStream` and bound a pass, so
a relay that never answers `OK` costs one idle wait, not one per event
(`GroupResult.uploadsLeft` counts what the next pass still owes).

`reconcileStreaming`, `syncPipeline` in `NostrClientNegentropySyncExt` are
implementation details — not part of the public surface.

---

_Keep this table in sync when you add a public `INostrClient` extension here._
