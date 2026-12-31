# Library-wide performance review

**Date:** 2026-11-06
**Status:** three passes shipped; what the backlog below does not mark done or declined is open
**Harness:** `quartz/src/jvmTest/.../nip01Core/prodbench/StageThroughputBenchmark.kt`
(`./gradlew :quartz:jvmTest --tests "*.StageThroughputBenchmark" -PstageBench=1 -i`)

## Where the time goes

20,000 unique events from `nostr_vitor_startup_data.json.gz` (mean 858 chars), JVM 21, 4-core
x86 cloud container, median of 7 warm passes:

| Stage | ns/event | events/s |
|---|---:|---:|
| `["EVENT",…]` frame → `Message` | 935–1,020 | ~1.0M |
| event JSON → `Event` | 910–1,000 | ~1.0M |
| `Event` → JSON | 1,560–1,700 | ~0.6M |
| id hash (preimage + SHA-256) | 1,750–1,940 | ~0.55M |
| **`verify()` (id + Schnorr)** | **36,000–38,700** | **~27k** |
| `Nip19Parser.parseAll(content)` | 2,550–2,830 | ~0.37M |
| `findHashtags(content)` | 400–720 | ~2M |
| `findIndexTagsWithPeople` | 130–590 | ~3M |

The core path is already lean. Kite parses at roughly 1 GB/s with no per-event scratch
allocation, and the id preimage streams into a thread-local digest. **Signature verification is
about 95% of ingest CPU**, so the levers that still matter are:

1. not verifying: duplicates, events already stored, stored rows re-read;
2. verifying in parallel, which the client already does (`ParallelEventVerifier`);
3. the store's read path.

Micro-tuning the parser further buys little.

## Shipped on this branch

| Change | Evidence |
|---|---|
| `CustomEmoji.assembleAnnotatedList`: one `indexOf` pass, unknown codes stay text | **Bug + 18×.** An unknown `:code:` re-added the preceding text and dropped itself (`10:30:00` → `10`,`10`,`00`); its closing colon can now open the next code (`:nope:soapbox:`). Cost on the corpus went from 3,750 to 207 ns/event, measured A/B against a copy of the old algorithm. |
| Native `sha256Of`/`sha256Into` hash the writer buffer's prefix in place | Removes one content-sized `copyOf` per id hash and verify on iOS, macOS and Linux, via crypto-kmp's `sha256Into(out, data, length)`. |
| `IngestQueue` and `ParallelEventVerifier` verify with workers that each pull the next index (`forEachIndexInParallel`) | Measured on 4 cores over real events, two runs. **Batch 256 (client default):** ~106–110k/s vs ~84–91k/s for the fixed chunks `ParallelEventVerifier` used, and ~86–96k/s for one `async` per event. **Batch 64 (`IngestQueue` default):** ~80–100k/s vs ~78–84k/s for per-event `async` (the old `IngestQueue`). An intermediate fixed-chunk version of `IngestQueue` on this branch measured 64–76k/s, a regression; the audit caught it before release. `IngestQueue` starts one worker per core rather than a fixed 8, so relays with more than 8 cores use all of them; `ParallelEventVerifier` keeps its `parallelism` setting (default 8). |
| `TagArray.any(predicate, extras)`, `forEachTagged`, `anyTagged`, `mapValueTagged` are `inline` | 46 call sites pass bound references (`ETag::isTagged`), which allocate a function object per call. **No change measured on HotSpot** (123 → 131 ns, noise: escape analysis already removes it). Kept for ART and Kotlin/Native, which lack HotSpot's escape analysis; not measured there. Binary-compatible: the JVM methods remain. |
| Gift-wrap send computes its one-shot conversation key outside `SharedKeyCache` | Each wrap left a dead entry, holding a throwaway private key, in the 200-slot process-wide LRU. |
| `Nip44v2.EncryptedInfo.encodePayload` builds one buffer | Was three `+` copies of the ciphertext. |
| SQLite batch insert uses one savepoint name | `"ev$index"` put two new SQL strings in the statement cache per row; NDJSON import batches 10k rows. |

## Second pass (2026-12-24)

Each one is its own commit, measured on a loaded 12-core Mac, JDK 25. Benchmarks are opt-in
(`-PrunLoadBenchmark=true` or `-PgcBench=1`).

| Change | Evidence |
|---|---|
| `RelayStats` keeps its per-relay stats in a `ConcurrentMap`, not a locked `LruCache` (cap 1,000 kept: evicts the relay touched longest ago that isn't connected) | `DispatchStageBenchmark.listenerFanout`, 4 relays at once, app listeners registered: 660–870 → 195–470 ns per EVENT frame. |
| `Filter.match` builds an internal `FilterMatchPlan` once: lists over 16 become hash sets, tag maps become arrays | `FilterMatchBenchmark`, ns/event hit/miss: 100 authors 84/163 → 6/8; 1,000 authors 860/4,317 → 8/11; 1,000 `#p` 1,026/3,659 → 17/27. 16 or fewer: parity. |
| Store insert hashes `p`/`e`/`a` tags with the precomputed name hash, into a `LongArray` | `TagIndexHashBenchmark`: 400 → 333 ns and 611 → 470 B per event; `store.batchInsert` 1,604 → 1,483 B/event. |
| `AdvertisedRelayListEvent.allWriteRelaysNorm()`/`allReadRelaysNorm()` parse once per event | `RelayListReadBenchmark`: ~370 ns and 111 B → 16 ns and 0 B per write+read pair. |
| `PGNParser` compiles its regexes once | `PgnParseBenchmark`: 102 → 82 µs per 80-ply game. |
| `DecryptCache` runs one decrypt at a time per cache; `cache` is `@Volatile` | `DecryptCacheTest`: 8 concurrent callers made 8 signer calls, now 1. |
| `SharedKeyCache` holds 1,000 keys, not 200 | `SharedKeyCacheBenchmark` (a model): NIP-17 seal misses 29% → 11% (1 account), 45% → 22% (3 accounts). |

Measured and not shipped: a public `IgnoresEventMessages` marker so `NostrClient` skips
listeners that ignore EVENTs. 12 OK-only listeners cost 48 → 34 ns per frame, against ~37 µs
of verify per unique event, and the app always registers EVENT readers (`RelayStats`,
`EventCollector`), so the empty-array fast path never runs. Not worth new public API.

## Third pass (2026-12-30)

4-core x86 cloud container, JDK 25, opt-in benchmarks (`-PrunLoadBenchmark=true`), each run three
times before and after, alternating (`VerifyAndInsertBenchmark`: twice, in one JVM).

| Change | Evidence |
|---|---|
| `verifyAndInsertAll`: parallel verify and one transaction per batch, used by `NegentropyStoreSync` | `VerifyAndInsertBenchmark`, 10,000 new events: 124–132 → 77–79 µs CPU and 117 → 46 µs wall per event. Events already stored: CPU unchanged (every copy is verified), wall 61 → 41 µs. |
| `PoolRequests` keeps subscription state and listeners in hash maps, not skip lists | `ClientFleetStressBenchmark`, 500 relays, 300 subscriptions, 160,000 frames (each event 8 times): 2.25 → 1.85 µs per EVENT, 0.89 → 0.72 µs per EOSE, 230 → 176 µs per relay connect. |
| `ConcurrentMap` off the JVM is the striped table `LargeCache` uses, not copy-on-write | `ConcurrentMapBenchmark`, linuxX64, 300 entries: overwrite 26,300 → 67 ns, insert and remove 61,000 → 154 ns. The row above needs it: on copy-on-write maps, opening and closing one subscription with 300 open had gone from 37 to 92 µs; it is back at 33–38 µs. With 4 locks per map instead of the 16 a big cache has, creating one takes 0.65 µs, not 1.5, and opening a subscription, REQs sent to 3, 20 or 100 relays, is no slower. All of it on linuxX64 in a debug build: an Apple lock is a Foundation object and costs more to create, and nobody has measured it there. |
| Id-only thread and comment accessors | `EventAccessorBenchmark`: `replyingTo` 86 → 44 ns, `threadRootIdOrSelf` 52 → 29 ns, `markedReplyTos` 101 → 70 ns. |
| `containedPost()` returns early when the content is no JSON object | 2,018 → 4 ns. |
| `Filter` checks the shape of `a` values | 100 of them: 8.5 → 2.6 µs, 26.5 KB → 136 B. |

With signatures verified elsewhere, that client's own work is about 15 µs per unique event (8
copies), against ~37 µs for its one signature check.

Measured and declined:

- **Relay → subscriptions index, and an incremental `connectedRelays`.** Nearly all of a connect is
  building and sending its 60 REQs; the connected set took 2 of 55 profile samples. A drop costs
  ~70 µs, so all 500 relays dropping costs ~35 ms.
- **One `Mac` per thread for NIP-44.** Building one costs 335 ns and re-keying one 63 ns, of 2.6 µs
  per decrypt, in a path dominated by a signature check and an ECDH. It would also keep the last
  message's key in a thread-local.

## Backlog, ranked

"Reported" means a reviewer read the code and, where noted, measured with a model. Each item
needs a benchmark in this repo before it lands.

### Store (largest remaining wins)

1. **Covering tag index.** *Done 2026-12-26 (schema v8, clustered by event instead:
   `archive/2026-12-26-sqlite-store-stress.md`).* `event_tags` is a rowid table, and `query_by_tags_hash_kind
   (tag_hash, kind, created_at DESC)` leaves out `event_header_row_id`, so every `#e/#p/#t` hit
   pays a table seek. The repo's own plan assertions say `USING INDEX`, not `COVERING`.
   - Reported, with a SQLite model at 2M tag rows: REQ 0.70 → 0.16 ms, COUNT 3.6 → 0.73 ms,
     136 vs 158 MB.
   - Fix: a `WITHOUT ROWID` table keyed on `(tag_hash, kind, created_at DESC,
     event_header_row_id)`, and dedup repeated tags before insert.
   - Needs a schema migration.
2. **Multi-filter REQs skip the merge executor and the profiles pin.** *Done 2026-12-26: the
   executor is gone and every filter gets the same plan.* `QueryBuilder` routes
   only `filters.size == 1` to `MergeQueryExecutor`, so a follow feed inside a multi-filter REQ
   is back on the 97 ms plan (vs 18.8 ms). Fix: run each filter on its own path and k-way merge
   the results, as `FsEventStore` does.
3. **Deferred-FTS catch-up runs `SELECT DISTINCT kind FROM event_headers` every batch and before
   every search REQ** (*done*: it pages by `row_id` past the watermark), under the writer lock, even when caught up. Reported: 27 ms at 1M rows
   without `sqlite_stat1`. Fix: check `MAX(row_id) > watermark` first.
4. **Sync ingest verifies duplicates and commits one event per transaction**
   (`VerifyAndInsert`, `NegentropyStoreSync`). Fix:
   - recompute the id, which is cheap;
   - skip the Schnorr check and the write when that id is already stored;
   - verify the rest in parallel and insert them as one batch.

   *Done 2026-12-30 for the last one (`verifyAndInsertAll`). The skip was declined: a store does
   not record which rows were verified, and some never were (`import --no-verify`, a mirror's
   `skipVerify`), so a stored id and signature do not prove a duplicate valid.*
5. *Done 2026-12-26, in SQL.* `MergeQueryExecutor` reads full rows for every stream head and picks the winner by a linear
   scan over k streams. Fix: project `(created_at, id, row_id)`, keep the heads in a heap, and
   fetch only the winners.
6. Smaller items:
   - query SQL varies per request (inlined `LIMIT`, `IN` arity), so the statement cache misses;
   - the expiration sweep has no index on `expiration`;
   - ids, pubkeys and sigs are stored as hex TEXT, about 15–25% of the database;
   - `FsIndexer` calls `createDirectories` before every hardlink;
   - `InterningEventStore` decodes rows it then discards.

### Relay client / server

1. *Done (second pass).* `FilterMatcher` checks `ids`, `authors` and tag values with linear `List.contains`, per event
   per filter, in live fan-out, paging, negentropy and projections. Fix: cache a `HashSet` on
   `Filter` for lists longer than about 16.
2. *Stats done, marker declined (second pass).* Every message reaches `RelayStats` (a synchronized `LruCache` get, one global lock per frame)
   and `RelayLogger` (builds its tag string before checking the level), even though neither
   reads EVENTs. Fix: an `IgnoresEventMessages` marker, a hash map for stats, and building the
   log tag lazily.
3. *`updateRelays` done (per-relay counts); the index declined, see the third pass.*
   `PoolRequests.updateRelays()` rescans every (sub, relay) pair on every subscribe or
   unsubscribe, and the connect, disconnect and cannot-connect handlers walk all subs. Fix: a
   relay → subs index.
4. *Done 2026-12-30.* `PoolRequests` keeps subscription state in `LargeCache`, which is a `ConcurrentSkipListMap`
   on the JVM, and an EVENT does two O(log S) string-compare walks. This is real but about
   0.1–0.3 µs against 37 µs of verify, so it's low priority.
5. *Declined, see the third pass.* `_connectedRelays.update { it + url }` copies the whole set on every connect, O(R²) in a
   connect storm. Fix: a persistent set.
6. *Done 2026-12-30.* Every `Filter(...)` or `copy()` validates `a` values by fully parsing them into `Address`.
   Fix: a structural pre-check.

### Event classes / content

1. *Done 2026-12-30.* Thread accessors build full `MarkedETag` objects, with relay-hint normalisation and interning,
   just to read an id:
   - `replyingTo()` makes up to three scans, plus `threadRootIdOrSelf`;
   - `CommentEvent.replyingTo*` builds four lists to take the last element of each.

   Fix: id-only parsers.
2. *Done for kinds 1 and 1111.* Hint providers build lists with `a + b + c` (41 expressions; kind 1 and kind 1111 are the
   hottest). Fix: fill one `ArrayList`.
3. *Early return done 2026-12-30; no cached field: apps read it about once per repost, and it
   would hold every reposted event twice.* `RepostEvent.containedPost()` re-parses the content on every call, and throws and catches an
   exception for empty content. Fix: an early return plus a cached field.
4. Smaller items: `IMetaTag.parse` (`split` per entry, a map copy per URL), bolt11 amounts
   (checksum plus regex plus `BigDecimal`), and the hint bloom filter (10 Murmur3 passes per
   add; double hashing would change the stored format).

### Crypto

0. **Open: `Secp256k1.verifySchnorrBatch` (pure Kotlin) sums signatures without random weights.** `(r1, s1+d)` and `(r2, s2-d)` each fail alone but pass together, so a batch that returns true does not prove each signature valid. Nothing in production calls it. A weighted BIP-340 batch was tried on this branch and reverted: it was 2.4–3.4× slower than this unweighted one on the JVM (31.7 vs 9.5 µs/sig at n=200; 24.9 µs with 64-bit weights), against 39 µs for native one-by-one.
1. *Done: `nip44DecryptOnce` keeps the wrap's key out of the cache.* Gift-wrap **receive** still inserts each one-shot ephemeral key into the 200-slot
   `SharedKeyCache`, which can evict real peers during a large DM sync and force a second ECDH
   for the seal. Fix: an admission policy (cache on the second sighting). The hit-rate effect is
   unmeasured.
2. *Declined, see the third pass.* A new JCA `Mac` per NIP-44 message (`MacInstance(...)` in `Nip44MessageKey`). Fix: a
   per-thread instance re-`init`ed per message. Benchmark it first.
3. Scrypt (NIP-49) allocates two `IntArray(16)` per Salsa round, about 4M per unlock. This is
   login latency, not ingest.
4. Missing APIs:
   - secp256k1-kmp exposes no parsed-pubkey or batch API, so the production path can't cache an
     author's lifted key across verifies;
   - crypto-kmp has no offset/length ChaCha20 or MAC overloads, which would let NIP-44 decode
     skip three `copyOfRange`s.

   Both are upstream requests.

## Checked and fine

- Kite reader and writer.
- `EventFactory` dispatch: four `lookupswitch` parts, sized under the JIT limit.
- The NIP-19 content scanner, `findHashtags`, and the `#[n]` scan.
- `SeenIds`.
- `EventVerifier`'s thread-local buffers.
- NIP-13 midstate mining.
- Gift-wrap unwrap: one parse per layer.
- `BasicRelayClient` send and receive.
- `CachingEventDecoder`.

The stdlib's `Array.mapNotNull` and `firstOrNull` are already inline, indexed loops. Rewriting
them to `fast*` gains nothing; the real costs are non-inline helpers and lists built and then
thrown away.
