# Store rules (STORE-F/W/D/C/S/N/O)

The full behavioral contract of the SQLite `EventStore`, as numbered rules. Paths are under
`quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/store/`. When you change
store behavior, update the rule here in the same PR and add a line to the
[Semantics changelog](#semantics-changelog) — downstream implementations pin Quartz by
commit and review pin bumps against this file. If a rule contradicts a test, the test wins
and this file has a bug.

## Kind classes (used throughout)

- **Replaceable**: kind `0`, kind `3`, and `10000 ≤ kind < 20000`.
- **Ephemeral**: `20000 ≤ kind < 30000`.
- **Addressable**: `30000 ≤ kind < 40000`.
- Everything else is a regular event.

---

## Filter matching (STORE-F)

**STORE-F01 — `since`/`until` are both inclusive.** `since` compiles to
`created_at >= ?`, `until` to `created_at <= ?` (`QueryBuilder` uses
`greaterThanOrEquals`/`lessThanOrEquals` everywhere). An event with
`created_at == since == until` matches.

**STORE-F02 — `ids` and `authors` are exact-match only.** They compile to `=`/`IN` against the
full 64-char hex columns. **NIP-01 prefix matching is NOT supported** anywhere in the store.
(`Filter`'s constructor logs one line for the first non-64-char id or author but still sends them;
they simply never match.)

**STORE-F03 — tag filter combination.** Within one tag name, values are **OR**
(`tag_hash IN (…)`). Across different tag names in the same filter, conditions are **AND**
(each extra name becomes another `event_tags` self-join). `tagsAll` (NIP-91 `&x` syntax) demands
**every listed value** be present on the event — one join + equality per value — and composes by
AND with any plain `tags` in the same filter.

**STORE-F04 — only single-letter tag names are indexed (by default).**
`DefaultIndexingStrategy.shouldIndex` indexes a tag iff `tag.size >= 2 &&
isIndexableTagName(tag[0])` (`nip01Core/tags/IndexableTagName.kt`: exactly one ASCII letter,
`a–z` or `A–Z`). A filter on a multi-letter or digit tag name (`#title`, `#alt`, `#1`) matches
**nothing** in the SQLite store. Deployments can widen `shouldIndex`, but the stock contract is
single-letter-only.

**STORE-F05 — `d` is special-cased out of the tag index.** `#d` values are matched against the
`event_headers.d_tag` column, not `event_tags` (`Filter.toFilterWithDTags()`). Consequences:
`#d` works on addressable events (which populate `d_tag`); when all `kinds` are addressable the
query adds `kind >= 30000 AND kind < 40000` to pin the addressable index. A non-empty value also
leaves out the `kinds` that aren't addressable, as none of their events can match. **Only use `#d` via
plain `tags`.** A `#d` under `tagsAll` is folded into the same `d_tag` condition on every path
(simple, tag-join, union, count, delete — `Filter.dTagValues()`), with OR semantics, and is
dropped when `tags["d"]` is also present. (An event has one d-tag, so AND-across-values could
never match anyway.)

**STORE-F06 — tag and author matching in the tag path is hash-based.** `event_tags` stores a
64-bit MurmurHash3 of `(tag name, value)` keyed by a per-database random seed (`SeedModule`,
`TagNameValueHasher`); the p/e/a-owner columns are hashes too. There is **no post-verification**
of hash matches, so a hash collision would return a false positive. Probability is negligible in
practice but nonzero — a parity harness comparing against an exact-match engine should know this
is the one place the reference can (theoretically) over-match.

**STORE-F07 — multiple filters are a union with dedup; `limit` is per-filter.** Each filter
becomes its own row-id subquery with its **own** `ORDER BY … LIMIT`; branches are combined with
SQL `UNION` (dedup by row). There is **no global limit** — a 3-filter query with limits
10/20/30 can return up to 60 events, presented in one merged `created_at DESC` ordering. NIP-45
counts and negentropy snapshots dedup the same way (`SELECT DISTINCT` / `UNION`).

**STORE-F08 — result ordering.** Non-search queries order `created_at DESC`. The `id ASC`
tiebreak on equal `created_at` is applied **only when
`IndexingStrategy.useAndIndexIdOnOrderBy = true`** — which is `false` in the client default
**and** in geode's relay preset. So by default, same-second ordering is unspecified (SQLite
returns them in storage order). Any newest-N is valid; a parity suite must not assert
same-`created_at` order unless it configures the flag. One extra caveat with the flag ON: a tag
filter picks its newest N from `event_tags`, which has no id column, so *which* same-second
events make the cut at the limit is unspecified; the ones returned are in `id ASC` order.

**STORE-F09 — row ids first, same rows.** With several authors or kinds and a `limit`, the store
picks row ids off a covering index and then reads only those rows. A filter without `kinds` that
no index serves gets `kind IN (every stored kind)`. Both are optimizations, not semantics:
`FollowFeedCorrectnessTest`, `TagWatcherCorrectnessTest` and `NoKindsQueryTest` compare them with
a plain filter over all events (ordering caveat per STORE-F08).

**STORE-F10 — empty filter.** `query(Filter())` / `count(Filter())` match **everything**
(`Filter.isEmpty()` → the "everything" query). `delete(Filter())` is deliberately asymmetric:
it deletes **nothing** and returns 0, so a stray empty filter can't wipe the store (documented
on `QueryBuilder.delete`). In a multi-filter REQ, COUNT or negentropy snapshot the empty filter
still matches everything, so the union does too (F07); only a multi-filter delete drops it.

**STORE-F11 — an empty list matches nothing.** NIP-01: a filter with an empty `ids`, `authors`,
`kinds` or `#x` list MUST NOT match any event, and an empty list is not an absent attribute
(`Filter.matchesNothing()`; `Filter.isEmpty()` is true for `{}` only). Alone it returns zero rows,
in a union it adds none, and a list of only such filters is empty, not everything; the same holds
for count, delete and negentropy snapshots. `tagsAll` (`&x`) is the exception: zero values are zero
conditions. The client never sends such a filter (`NostrClient` drops it and answers its EOSE).

**STORE-F12 — `limit` edge cases.** `limit = 0` compiles to `LIMIT 0` → zero rows.
`limit = null` means unbounded. A negative limit is clamped to `LIMIT 0` → zero rows on every
path (query/count/delete/union/negentropy); SQLite alone would read `LIMIT -1` as unbounded.
The relay's `LimitsPolicy` never lets one reach the store from a REQ: it serves it like an absent
limit (`defaultLimit`, else `maxLimit`), and drops it from a COUNT.

**STORE-F13 — the in-memory matcher is a separate (simpler) implementation.**
`Filter.match(event)` (`FilterMatcher`) is used for live-stream matching, not storage queries;
it checks ids/authors/kinds/tags/tagsAll/since/until but not `search` or `limit`. Parity work
targets the SQL semantics above, not `FilterMatcher`. The relay's live tail adds `search` on top
of it for Quartz's SQLite store (STORE-S07).

---

## Write path (STORE-W)

Inserts run every module in one transaction: header+tags → NIP-09 side effects → expiration
row → FTS row → vanish side effects. A trigger `RAISE(ABORT, …)` rejects the whole row with the
messages quoted below (they surface as the NIP-01 `OK false` reason).

**STORE-W01 — replaceable supersession.** Unique index on `(kind, pubkey)` for replaceable
kinds. A `BEFORE INSERT` trigger deletes any stored version that is *older* — meaning
`created_at` smaller, **or equal `created_at` with lexicographically larger id** (NIP-01
lowest-id-wins). Inserting a version that is *not* newer under that ordering leaves the stored
row in place and fails the unique index → rejected with `RejectionReason.REPLACED`
(`replaced: a newer version exists`), which the relay session answers with `OK false`: the
event was not written, and NIP-01's `true` means accepted. Same reply strfry gives
(`false, "replaced: have newer event"`); nostr-rs-relay answers `true, "duplicate:"` instead,
and `RejectionReason.SUPERSEDED`, which did the same, is deprecated. Net contract: exactly one
version stored; newest wins; ties broken by lowest id; older re-inserts blocked and reported as
such.

**STORE-W02 — addressable supersession.** Same as W01 with unique index
`(kind, pubkey, d_tag)` over `30000 ≤ kind < 40000`. The address comes from the **kind number**
(`Event.addressOrNull()`), never from the parsed class, so kinds Quartz has no class for are
replaced, found by `#d` and deleted by address like any other. An event with no `d` tag has the
address of `d = ""`.

**STORE-W03 — ephemeral events are never stored but are acked as accepted.**
`insert()` returns silently and `batchInsert` reports `Accepted` for `20000 ≤ kind < 30000`
without writing (the live relay stream still broadcasts them). A DB-level backstop trigger
(`blocked: cannot store ephemeral events`) rejects any that sneak past the app-level check.

**STORE-W04 — expired events are rejected at insert.** App-level check
(`event.isExpired()`) plus a trigger on the expiration-row insert
(`blocked: this event is expired` when `expiration <= unixepoch()`). Single-event `insert`
**throws**; `batchInsert` returns `Rejected`.

**STORE-W05 — expiry is enforced at insert and by sweep, NOT at query time.** Events with a
future `expiration` store a row in `event_expirations`. Nothing filters them out of queries
after the timestamp passes: **a query between expiry and the next `deleteExpiredEvents()` sweep
returns the expired event.** Operators run the sweep periodically (README recommends ~15 min).
Re-inserting an already-expired event after the sweep is rejected per W04.

**STORE-W06 — GiftWrap ownership is the recipient.** For kind 1059 the store computes
`pubkey_owner_hash` from the `p`-tag recipient (falling back to the random signer key if
absent). All owner-scoped machinery — NIP-09 re-insert blocking, NIP-62 vanish deletion and
blocking — operates on that owner hash, so **a user's deletions/vanish remove giftwraps
addressed to them**, even though the wrap's `pubkey` is a one-time key. (Consequently GiftWraps
are also excluded from `authorsMissingOutbox()`.)

**STORE-W07 — immutability.** `event_headers`/`event_tags` rows are never updated
(`BEFORE UPDATE` triggers abort). All supersession is delete + insert; `event_tags`,
`event_expirations`, `event_vanish`, and the FTS row follow the header by
`ON DELETE CASCADE` / trigger.

**STORE-W08 — batch insert.** One outer transaction, one SAVEPOINT per row: a bad row rolls
back alone and reports `Rejected(reason)`; the rest commit. If the **outer commit** fails, every
entry is treated as `Rejected` (the `IEventStore.batchInsert` contract). Outcomes are returned
in input order; OK frames pair by event id, not order. On a full disk or an I/O error SQLite may
end the whole transaction in the middle of a row: the batch then **throws** and nothing of it is
stored, so an event reported `Accepted` always is. `transaction { }` puts each insert in a savepoint
too: a refused insert the body catches leaves nothing behind, and a lost transaction fails whole.

**STORE-W09 — a failed row is classified against the database, not against the driver's
exception text.** `SQLiteEventStore.classifyRowError` rolls the row's savepoint back and then
asks the connection (which now shows pre-insert state): id already present → `DUPLICATE`;
a stored version that beats this one at the replaceable/addressable coordinate (the exact
complement of the supersession predicate in W01/W02) → `REPLACED`; otherwise `Failed`.
Message text is only a fast path and a fallback for trigger RAISEs (`blocked:`, `not allowed`),
which leave no database-visible trace. This matters because the message is driver-specific —
the bundled JVM driver writes `UNIQUE constraint failed: event_headers.id`, Android's throws an
`android.database.SQLException` with a **null** message — so a text-only classifier answered
`OK false` on Android for events the store already held. Corollary: re-offering a stored
replaceable/addressable event **byte-for-byte** is `DUPLICATE` (`OK true`: it is stored), not
`REPLACED` (it violates both indexes and only the id answer is driver-independent); a stale
*different* version is `REPLACED` (`OK false`: it is not).

**STORE-W10 — text comes back char for char.** An event's id and signature cover its text, and
SQLite's UTF-16 conversion drops a leading U+FEFF and turns U+FFFE, U+FFFF and unpaired surrogates
into U+FFFD; the native driver ends text at its first NUL. `content` holding one is stored as a blob of JSON (`bindContent` / `getContent` in
`EventText.kt`; read the column through them), and the `tags` JSON escapes them as `\uXXXX`.

---

## Deletion lifecycle — NIP-09 / NIP-62 (STORE-D)

**STORE-D01 — delete by id.** A kind-5's `e` tags delete stored events with those ids **whose
owner is the kind-5's author** (`pubkey_owner_hash` match — recipient for giftwraps per W06).
The id path has **no timestamp condition**: it deletes the target regardless of the relative
`created_at` values.

**STORE-D02 — delete by address.** A kind-5's `a` tags delete events at that
`(kind, pubkey, d_tag)` coordinate with `created_at <= deletion.created_at` — **inclusive**; a
version newer than the deletion survives. Only coordinates whose pubkey equals the kind-5's
author are honored. Replaceable coordinates (`kind:pubkey:` with no d-tag) get the same
`created_at <=` treatment against `(kind, pubkey)`; one with a d (`10002:<pubkey>:x`) is no
replaceable's address and deletes nothing. A kind-5 may name any number of ids and addresses.

**STORE-D03 — cross-author kind-5s are stored but inert.** A deletion naming someone else's
events is inserted like any regular event (it may be useful to other relays/clients) but its
delete pass removes zero rows and creates no blocking.

**STORE-D04 — re-insert blocking.** A `BEFORE INSERT` trigger rejects
(`blocked: a deletion event exists`) any event whose id (`e`-hash) **or** address (`a`-hash) is
named by a stored kind-5 from the same owner with `deletion.created_at >= event.created_at`.
Note the asymmetry with D01: a *backdated* id-deletion (older `created_at` than its target)
still deletes on arrival, but would not block a later re-insert.

**STORE-D05 — a kind-5 against a kind-5 or a kind-62 has no effect.** NIP-09 ("Publishing a
deletion request event against a deletion request has no effect") and NIP-62 (the same for a
request to vanish). The id path (D01) skips kinds 5 and 62 (`kind NOT IN (5, 62)`), and the
`reject_deleted_events` trigger (D04) runs only `WHEN NEW.kind NOT IN (5, 62)`, so a kind-5 naming
one neither deletes it nor blocks it from arriving later, and tombstones are never revocable by
another kind-5. Neither kind is replaceable/addressable, so no `a` tag reaches them. Vanish
(D07) and manual deletes (D08) still remove kind 5s. Existing databases get the new trigger
from the v5 → v6 migration. The filesystem store matches (`FsEventStore.tombstoneRejection`,
`processDeletion`), as does vespa-eventstore.

**STORE-D06 — NIP-62 vanish is relay-scoped.** A kind-62 only cascades when
`shouldVanishFrom(relay)` — its `relay` tags name this store's `relay` URL or `ALL_RELAYS`.
(A store constructed with `relay = null` matches only `ALL_RELAYS` requests.) Out-of-scope
vanish events are stored as regular events with no side effects.

**STORE-D07 — vanish scope and horizon.** An in-scope vanish deletes every event whose
**owner** (W06) is the vanishing pubkey with `created_at < vanish.created_at` (strict — the
vanish event itself survives), and blocks inserts of owned events with
`created_at <= vanish.created_at` (`blocked: a request to vanish event exists`; note blocking is
inclusive where deletion is strict). Newer vanish requests supersede older ones per pubkey
(unique on `pubkey_hash`).

**STORE-D08 — manual deletes.** `delete(id)` removes one row unconditionally (no blocking
created). `delete(filter)` deletes matching rows honoring per-filter limits, with the F10
empty-filter no-op guard. Neither creates re-insert blocking — only stored kind-5/kind-62
events do that.

---

## NIP-45 count (STORE-C)

**STORE-C01 — count = size of the deduped match set, honoring per-filter limits.** Single
filter: `COUNT(*)` over that filter's row-id subquery (including its `LIMIT`, so
`count(Filter(kinds=…, limit=10))` is at most 10). Multiple filters: branches are `UNION`ed
(dedup) **before** counting — an event matching several filters counts once. FTS-off + search
term → 0 (F-series search rules apply).

---

## NIP-50 search inside the store (STORE-S)

The indexing surface (which kinds are searchable, what text they contribute) is in SKILL.md
and `searchable-kinds.md`; these rules are the store's query-side contract.

**STORE-S01 — extension stripping at the store boundary.** Every filter-accepting method runs
`strippingSearchExtensions()`: NIP-50 `key:value` tokens (`include:spam`, `domain:…`, …) are
removed before FTS. Unsupported extensions are **ignored, never matched as literal text and
never match-nothing** — an extensions-only search collapses to an unconstrained query. That holds
for any blank (empty or whitespace) search on every path — tag joins, unions, counts and deletes
neither `MATCH` nor join `event_fts` for it, so it never narrows a filter to FTS-indexed kinds, and
a filter that is otherwise empty is the empty filter (F10: `delete` removes nothing). Stores
that *do* implement extensions receive the raw string through the relay layer and parse it with
`nip50Search.SearchQuery.parse` (see the `IEventStore` KDoc).

**STORE-S02 — relevance ordering.** Search results order by FTS5 `bm25` rank (best match
first), with `created_at DESC` only as tiebreak; the `LIMIT` keeps the most *relevant* N, not
the newest N. A multi-filter REQ is relevance-ordered only when **every** filter carries a
search term (best/min rank per event across branches); mixing search and non-search filters
falls back to `created_at DESC`.

**STORE-S03 — search combines by AND with the structural parts** (ids/authors/kinds/tags/
since/until) of the same filter — an FTS `MATCH` join on top of the normal conditions.

**STORE-S04 — any string is a search.** `FtsQuery` parses the (post-strip) string, for both stores,
into an FTS5 `MATCH` that always parses; a raw one failed the REQ on `it's`, `#bitcoin` or `vitor.com`.
Words are ANDed; one with punctuation matches as its parts in a row (`foo-bar` = `"foo bar"`).
`"phrases"`, `prefix*`, `AND`/`OR`/`NOT` and parentheses work where they form an expression, else
they are words. `-` and `NOT` exclude the one word, phrase or group after them, within the group they
are in, and match nothing alone. A word with nothing to index (`!`, `⚡`) is no condition, and matches
nothing alone. A search past 128 different words, 16 prefixes or 8 nested groups matches nothing:
dropping a part would answer, or delete, more than was asked. FTS5's `NEAR()`, `^` and column filters
are not reachable. The filesystem store knows which words an event has, not where: a phrase there is
all of its words, anywhere.
Tokenization details live in `FullTextSearchModule` (see SKILL.md › How the stores index).

**STORE-S05 — FTS off.** With `IndexingStrategy.indexFullTextSearch = false`: a filter with a
non-blank search term matches **nothing** (query/count/delete alike); a blank search imposes no
constraint. Everything else is unchanged.

**STORE-S06 — deferred FTS.** Relays may set `deferFullTextSearchIndexing = true` (geode does):
tokenization moves off the insert path to a watermark-driven catch-up
(`needsFtsCatchUp`/`ftsCatchUp`), and search queries drain the backlog first — so NIP-50
results are exactly as fresh as the synchronous path.

**STORE-S07 — a live event is held to the REQ's `search` too.** After EOSE, `LiveEventStore` over
Quartz's SQLite store forwards an event to a search filter only when its indexed text answers the
search (`LiveSearch`: the same `FtsQuery` as S04, over the same words). Common code cannot fold every
accent, so where one letter may be another it lets the event through: it may forward an event the
store would not find, never keep back one it would (`LiveSearchAgreesWithStoreTest`). Any other
store's reading of a search is its own, so its live events are not judged.

---

## Negentropy / NIP-77 (STORE-N)

**STORE-N01 —** `snapshotIdsForNegentropy(filters)` returns `(created_at, id)` pairs under the
**same filter semantics as `query`** (per-filter limits included, multi-filter dedup), order
unspecified (negentropy re-sorts). `maxEntries` returns up to `maxEntries + 1` as an overflow
sentinel. `liveNegentropySnapshot` serves full-corpus NEG-OPENs from an in-memory index when
`maintainLiveNegentropyIndex` is on; the delta plumbing in `SQLiteEventStore` keeps it exact
across replaceable displacement, kind-5s, and vanish (invalidate-and-rebuild for the
non-itemizable cases).

**STORE-N02 —** `sealedNegentropyStorage(filters, maxEntries)` is the same set sealed, `null`
past `maxEntries`; the relay's `LiveEventStore` builds every NEG-OPEN's storage through it, after
`liveNegentropySnapshot` for an empty filter (for an unauthenticated caller, or any caller of the
SQLite store: the index is the ungated set). The default seals `snapshotIdsForNegentropy`'s list;
a store that walks its ids overrides it to insert each page straight into the storage, so a
single-filter snapshot holds no per-id objects (a multi-filter one still dedups by id). An
override answers exactly the set STORE-N01 does, and a decorator forwards it or loses the
streaming.

---

## Caller identity / observer lens (STORE-O)

The built-in stores ignore the observer; these rules bound what an observer-relative store
(Vespa's web-of-trust store, a "for-you" backend) may do with it. Normative text:
`StoreQueryContext.kt` KDoc.

**STORE-O01 — the observer is a lens, and a lens may gate.** `coroutineContext[StoreQueryContext]`
carries the connection's NIP-42 identities. A store may **rank** by them and may **gate** by
them — answer a subset of the filter's match set (a trust floor). It may never **widen** (return
an event the filter does not match), and `query`, `count` and `snapshotIdsForNegentropy` under
the same observer answer the same set. Whether a caller may read at all stays in the relay
policy; a gate is not access control.

**STORE-O02 — the observer is the first key that authenticated.** `authenticatedUsers`
iterates in authentication order (`RelaySession` appends with `Set.plus`, which keeps order;
re-authenticating a key does not move it) and `observer` is its first element, so a connection
that adds a second identity keeps its lens. Absent element = unauthenticated (or direct store
use): fall back to an operator default, or no gate.

---

## Configuration presets

- **Client default** (`DefaultIndexingStrategy()`): FTS on (synchronous), optional indexes off,
  `useAndIndexIdOnOrderBy` off, no live negentropy index.
- **Relay preset** (geode's `relayIndexingStrategy()`): adds created_at-alone, pubkey-alone and
  tag+kind+pubkey indexes, defers FTS, maintains the live negentropy index — still leaves
  `useAndIndexIdOnOrderBy` off.
- Flag-gated indexes are runtime config, not schema: flipping one on an existing DB builds the
  index on next open (`ensureOptionalIndexes`), no migration.

## Semantics changelog

Add one line per behavior change, newest first: `YYYY-MM-DD <short sha> <rule id> — what changed`.

- 2026-12-27 (pending) STORE-S07 — live events are held to a filter's `search` on the SQLite store.
  Before, a search REQ received every new event of its other fields after EOSE.
- 2026-12-27 (pending) STORE-W10 — text SQLite would alter is stored losslessly. Before, an event with
  one was answered `OK true` and served with a signature that no longer verified.
- 2026-12-27 (pending) STORE-F03 — any number of `tagsAll` values works; the 65th failed the REQ.
- 2026-12-27 (pending) STORE-S03, F10, D04 — the filesystem store applies a `search` next to `ids`
  (a delete removed the rest too), deletes nothing for a blank search (it deleted everything), and
  keeps an author's deletion of an event that a stranger's kind 5 named first.
- 2026-12-27 (pending) `ObservableEventStore` announces changes in the order they were made, and only
  what the store did: a delete by `search` or `limit` names the ids it removed, and an insert the store
  dropped is not announced. A slow collector no longer holds up writes; it costs memory instead.
- 2026-12-27 (pending) STORE-W02, D02 — a replaceable or addressable kind Quartz has no class for is
  replaced, found by `#d`, and deleted and blocked by address. The v8 migration gives stored ones
  their address and keeps the winner of each. `10002:<pubkey>:x` no longer deletes the 10002 (it
  never blocked it). Both stores.
- 2026-12-27 (pending) STORE-D02 — a kind 5 naming over 32,766 ids or 1,000 kinds is stored and
  applied; it was `Failed`, which clients retry.
- 2026-12-27 (pending) STORE-S04 — `-(group)` excludes the group, an exclusion stays in its group,
  oversized searches match nothing, and the filesystem store reads the same expressions. Removing a
  NIP-50 extension keeps the rest of the search as typed.
- 2026-12-27 (pending) STORE-W02 — opening a filesystem store once gives stored addressable events of
  a kind without a class their address, as SQLite's v8 does: older versions go.
- 2026-12-27 (pending) STORE-S04 — punctuation in a search no longer fails the REQ, and `-word` excludes.
- 2026-12-27 (pending) STORE-W08 — a batch whose transaction SQLite ended (full disk, I/O error)
  throws. It reported rows as `Accepted` that were rolled back.
- 2026-12-26 (pending) STORE-F08, F09 — `MergeQueryExecutor` is gone and schema v8 clusters
  `event_tags` by event. The same rows match; among events of the same second, others may make the
  cut at a `limit`, and with `useAndIndexIdOnOrderBy` tag results are now `id ASC` within a second.
- 2026-12-24 (pending) STORE-F11 — an empty list (`kinds`, `authors`, `ids`, `#x`) matches nothing on
  every path, as NIP-01 now says. Before, a multi-filter REQ, a count and a snapshot dropped the
  filter, and one with only empty lists read as `{}` and returned the whole store.
- 2026-11-25 (pending) STORE-N02 — `LiveEventStore`'s snapshot cache no longer drops a `search`
  filter's snapshot on every write when the store says its search is local
  (`searchIsFilterLocal`: it only narrows the other fields' set by each event's own facts, or by
  state `writeIsFilterLocal` guards); it is judged by its other fields instead. Default: true on
  the SQLite store (its NEG-OPEN set for a search is the FTS match cut by `created_at`, never
  bm25), false elsewhere.
- 2026-11-25 (pending) STORE-N02 — `LiveEventStore` asks `liveNegentropySnapshot` only for an
  unauthenticated NEG-OPEN or a caller of the SQLite store; an authenticated caller of any other
  store is walked under its lens. Its snapshot cache keeps several snapshots and drops only those a
  write can change (by these rules: W01/W02 supersession, D01/D02/D07 deletion, W06 ownership);
  a store that gates answers which writes feed its gate (`writeIsFilterLocal`).
- 2026-11-23 (pending) STORE-N02/O01 — the SQLite store now overrides `sealedNegentropyStorage`
  (rows stream into the storage), and the relay builds a NEG-OPEN's storage under the caller's
  `StoreQueryContext` (`SessionBackend.sealedNegentropyStorage(ctx, …)`), draining a deferred FTS
  backlog first for a search filter and caching it per caller. Schema v7 adds
  `query_by_owner_created (pubkey_owner_hash, created_at)` for the vanish delete.
- 2026-10-30 (pending) F07 — the filesystem store now returns a multi-filter REQ in one merged
  `created_at DESC` order (it concatenated per filter); found by the conformance battery.

- 2026-10-30 (pending) D05 — a kind-5 no longer deletes a kind-5 or a kind-62, and no longer
  blocks one from being inserted (SQLite schema v6 replaces the trigger; the fs store matches).
  Previously the same author's second kind-5 removed the first and un-blocked its targets.

- 2026-10-30 (pending) O01, O02 — written. The `StoreQueryContext` contract used to say the
  observer "must never change which events match" while listing trust floors as an example; it
  now allows gating (subset only, consistent across query/count/snapshot), and `observer` is
  defined as the first authenticated key instead of "one of" an unordered set.

- 2026-10-16 (pending) F05 — a `tagsAll` `#d` is no longer ignored on the tag-join/union/count/
  delete paths; `delete(Filter(tagsAll = {"d": [x]}))` used to delete every row.
- 2026-10-16 (pending) S01, S05 — a blank search no longer joins `event_fts` on the tag/union/
  count/delete paths (it dropped every non-searchable kind, e.g. reactions under `#e` +
  `include:spam`), a whitespace-only search no longer reaches FTS5 `MATCH` (syntax error), and a
  blank-search-only filter deletes nothing.
- 2026-10-16 (pending) F12 — a negative `limit` is clamped to zero rows instead of compiling to
  SQLite's unbounded `LIMIT -1`; `LimitsPolicy` maps it to the default/max page on a REQ.
- 2026-09-27 (pending) W01/W02, W09 — a stale replaceable/addressable version is `REPLACED`
  (`replaced:` → `OK false`) again, not `SUPERSEDED` (`duplicate:` → `OK true`): it is not
  written, and `OK true` told the client it was. `SUPERSEDED` is deprecated. Byte-for-byte
  re-offers stay `DUPLICATE`.
- 2026-09-18 (pending) W09, W01/W02 — insert-failure classification now queries the database
  instead of parsing the driver's exception message (Android's is null, so duplicates were
  reported as `Failed`/`OK false`). A byte-for-byte re-offer of a stored replaceable/addressable
  event now reports `DUPLICATE` where the JVM driver previously reported `SUPERSEDED`; both are
  `duplicate:` → `OK true`, so the wire answer is unchanged.
- 2026-08-04 (baseline) — rules F01–F13, W01–W08, D01–D08, C01, S01–S06, N01 written from the
  code at the time this skill was introduced. Changes before this date are not itemized;
  archaeology starts at `git log` on `nip01Core/store/`.
