# SQLite event store: faults and hostile input, and what they broke

**Status: shipped** (in schema v8). The second stress round; the first
([2026-12-26-sqlite-store-stress.md](2026-12-26-sqlite-store-stress.md)) measured speed, this one
looks for wrong answers and lost data.

## How

| Test | What it does |
|---|---|
| `StoreModelFuzzTest` | Random inserts, batches, transactions, deletes, vanishes, maintenance and reopens over random index settings. After each step the store, its live negentropy index, queries, counts, unions and snapshots must match a plain list that follows the STORE rules. 25 seeds in the suite; `fuzz.first` and `fuzz.seeds` run others (2,300 seeds of 40 steps agreed). |
| `StoreFaultTest` | Cancelled readers, a disk that fills up under each possible statement, `kill -9` during writes, three processes creating and writing one file, `close()` under load. |
| `HostileInputTest` | 5,000 random search strings, byte order marks and NULs in content, a kind 5 with 40,000 ids. |

## What was wrong

1. **A cancelled read could take its connection with it.** `Channel.receive()` drops the element when
   its caller is cancelled in the instant it is handed over. A relay cancels a REQ whenever a client
   closes one; after four such losses no read ever ran again, and `close()` spun forever.
2. **A full disk lost events already reported stored.** SQLite can end the whole transaction, not
   just the row. The batch went on without one: earlier rows were gone though `Accepted`, later
   ones committed by themselves, and the live negentropy index followed the wrong story.
3. **Ordinary searches failed**: any with `'`, `-`, `#`, `@`, `.`, `,` or `!` was an FTS5 syntax error.
4. **Kinds Quartz has no class for were never replaced**, and `#d` and deletion by address missed them.
   The file store had the same gap.
5. **Two processes creating one file collided**, as two `amy` runs could: "table already exists", or
   "database is locked" from a pragma that ran before `busy_timeout` was set (8 of 100 opens; now 0 of 240).
6. A kind 5 with over 32,766 ids, or addresses of over 1,000 kinds, was `Failed`, which clients retry.
7. Content starting with a byte order mark lost it, so the event no longer matched its id.
8. `10002:<pubkey>:x` deleted the 10002 but did not block it from coming back.

## What held

Nothing reported stored was lost to `kill -9`, and the file was sound after each. The first round's
migration, WAL reset and query changes gave no wrong answer.

## Known limits

- `PRAGMA synchronous = OFF`: a power cut or OS crash is not covered, by design.
- SQLite reads U+FFFE and U+FFFF back as U+FFFD, and half a surrogate pair does not survive. An event
  holding one is served with content that does not match its id.
- `#d: [""]` also matches replaceable events, whose address has an empty `d`.
- A filter with over 32,766 values, or a REQ with over 500 filters, still fails.

## Audit of these changes

Two reviews of the branch, each finding reproduced or traced before it was fixed. Before → after on
100k events in memory:

| Case | Before | After |
|---|---|---|
| v8 migration, 15k events of a kind with no class, one author | 163 s | 2.1 s |
| search of one word 400 times | 8.1 s | 51 ms |
| search of 300 one-letter prefixes | 1.9 s | 1 ms (finds nothing) |
| memory after 300 deletions, each naming a different number of events | +695 MB | +3 MB |
| negentropy snapshot, one author, no kinds, client indexes | 31 ms | 0.4 ms |

Also fixed: `-(group)` required the group; `NOT` chains and nested groups still failed the REQ; a
removed extension reordered the search; a failed open left its connection; the v8 migration sorted in
memory under `temp_store = MEMORY`, and dropped an operator's indexes and the `ANALYZE` statistics of
`event_tags`.

Left as they are: live events are not matched against a `search` (STORE-F13); `d` tags that start
with a byte order mark lose it in the `d_tag` column (not run, inferred from the same loss in
`content`); a tag filter of several values with no `kinds` reads all of their rows.
