# SQLite event store: stress test at 1M events, and what it changed

**Status: shipped** (schema v8). Harness: `EventStoreStress.kt` (`nip01Core/relay/prodbench/`), a
`main` with `build`, `query`, `write` and `mixed` modes and a synthetic corpus: 1M events
(942k stored after replacement), 20k authors with a long tail, 4.75M tags. Two profiles: *client* (`DefaultIndexingStrategy`, what `amy`
uses) and *relay* (geode's preset). 4 cores, 15 GB. Old and new ran on the same database files with
the same seeds; every one of the 43 query shapes returned the same rows on both (digest compared).

## What was wrong

1. **The write-ahead log never stopped growing under load.** SQLite starts the log over only at a
   moment with no reader on it. With 8 readers and a writer it reached 1.5 to 4.4 GB in 20 s, and
   reads slow down with it.
2. **The Kotlin k-way merge cost more than the query it replaced.** One cursor per author and kind,
   each reading whole rows, 5 to 40 ms for a follow feed. SQLite does the same merge itself over a
   covering index in 1.5 to 3.5 ms. A second filter in the REQ skipped it anyway.
3. **No `kinds` on a client store meant a full scan**: every index starts with the kind. `{limit:
   500}` took 2.3 s, one author's latest 100 took 72 ms.
4. **Every tag hit paid a second lookup**, because the tag indexes did not hold the event's row id.

## What changed

- `event_tags` is `WITHOUT ROWID`, `PRIMARY KEY (event_header_row_id, tag_hash)`. SQLite appends the
  primary key to each index, so all tag indexes now cover, and `fk_event_tags_header_id` is gone.
- Several authors or kinds with a `limit` pick row ids off the covering index, then read only the
  rows that made the cut. `MergeQueryExecutor` is deleted. The index is pinned, so `ANALYZE`
  cannot move the plan.
- A filter without `kinds`, where no index serves it, gets `kind IN (every stored kind)`, listed by
  a recursive CTE at one seek per kind. The same for one tag value without kinds.
- `SQLiteConnectionPool` empties the log past 256 MB, waiting at most 250 ms for running reads, and
  `journal_size_limit` trims the file to 64 MB.

## Results (p50 ms, old → new)

| Query | client | relay |
|---|---|---|
| firehose, limit 500 | 2,316 → 1.7 | 1.1 → 1.3 |
| firehose, since 1 h | 249 → 4.4 | 3.3 → 3.7 |
| one author, no kinds | 72 → 0.8 | 0.7 → 0.6 |
| home 150 authors × 2 kinds | 4.1 → 1.6 | 6.3 → 1.3 |
| home 500 × 2 kinds | 33 → 3.4 | 36 → 2.8 |
| home 500 × 14 kinds | 8.1 → 5.4 | 10 → 4.4 |
| home 500, no kinds | 771 → 11 | 11 → 2.6 |
| inbox `#p`, no kinds (max) | 120 → 11 | 125 → 11 |
| REQ of home + inbox + metadata (max) | 8.8 → 8.0 | 67 → 8.8 |
| count of the hottest tag | 239 → 15 | 837 → 15 |
| followers count | 4.9 → 0.14 | 6.7 → 0.15 |
| `#p` × 200 from 500 authors | 2.1 → 2.1 | **20 → 26** |
| common-word search | 178 → 185 | 189 → 150 |

| Mixed: 8 readers + 1 writer, 20 s | client | relay |
|---|---|---|
| reads/s | 14 → 442 | 80 → 525 |
| read p99 ms | 7,201 → 159 | 1,352 → 72 |
| events written/s | 2,602 → 2,371 | 563 → 1,430 |
| largest log, MB | 4,156 → 562 | 1,499 → 299 |

The mixed run is on a shared disk and varies: the old relay build wrote 563, 1,248 and 1,558 events/s
in three runs, the reads never came close. Writes alone did not move (195 µs per event client, 310
relay, in batches of 100). The file is 110 to 120 MB smaller per 1M events.

**The upgrade is one-time and blocks opening the store**: 13 s (client) to 23 s (relay) per 1M
events, in one transaction. Don't go back to an older Quartz on an upgraded file: it opens it, but
plainly inserts each tag, so an event that repeats a tag fails and rolls its transaction back.

## Tried and left alone

- `cache_size` 128 MB and `wal_autocheckpoint` 16,000: no difference outside noise.
- Emptying the log at 64 MB: writes 25% slower on tmpfs, reads no faster.
- Search: the time is bm25 over every match. Only dropping the `created_at` tie-break helps (~40%),
  which would change STORE-S02.
- An index on `expiration`: a sweep with nothing due already takes 1.5 ms.

## Left open

- `#p` × 200 values from 500 authors on a relay without statistics seeks every pair. With `ANALYZE`
  (geode's periodic `optimize()`) it is 1.6 ms.
- Naming the kinds bets on few of them. A store with 5,000 stored kinds and no pubkey index answers
  500 authors in 350 ms where the scan took 20 (100k events). Geode has the index.
- A filter with more than 32,766 values, or a REQ with more than 500 filters, fails with SQLite's
  "too many SQL variables" / "too many terms in compound SELECT", as before.
- A replaced 1,000-follow kind 3 costs 13 ms (client) to 29 ms (relay): every tag leaves and enters
  four or five indexes.
- Ids, pubkeys and signatures are still hex text.
