# Event stores: nine more kinds of stress, and what they broke

**Status: shipped.** The third stress round, after [speed](2026-12-26-sqlite-store-stress.md) and
[faults](2026-12-27-sqlite-store-faults.md). Nine separate tests, most of them of what surrounds the
SQLite store: its upgrades, closing, callers, power cuts, and the filesystem store.

| Test | Result for the SQLite store |
|---|---|
| Upgrades from v2 to v7, 460 files, against a fresh store | Answers right; two ways to never open again (below) |
| 190,000 query checks against brute force, all index settings, with and without `ANALYZE` | No wrong answer; slow plans (below) |
| Concurrent reads and writes, each checked against the possible orders | Linearizable |
| A relay over sockets: 14 million deliveries, 71,000 `OK`s | None lost, doubled or wrong |
| Simulated power cuts | 130 of 200 left a file that didn't open; with `synchronous = NORMAL`, 0 of 400 |
| Hostile events, long runs, resource limits, every system call failing in turn | Below |

## What was wrong

**SQLite store**
1. **The v8 upgrade ran a small relay out of memory, at every start.** The bundled SQLite sorts only in
   memory (`TEMP_STORE=3`), whatever `temp_store` says: 0.6 GB for 940k events. Past a million tags the
   indexes are now made before the copy, which needs no sort.
2. **A view or trigger of the operator's that reads `event_tags`, or any broken view, stopped the upgrade.**
3. **`close()` could spin forever**, when a waiting write had to run on the thread that was closing.
4. **A search with `kinds` and `since` took up to 72 s**: SQLite read the events first and ran the search
   again for each. It always starts from the search now: 0.1 to 0.2 s for a word in every one of 50k events.
5. After `optimize()`, 100 `ids` with `kinds` read the whole kind (260 ms, 1 ms now). `#d` alone read
   the whole table.
6. A cancelled query ran to its end and kept its connection.
7. The expiry sweep held the writer for all it deleted; a deferred store indexed everything again after a
   reindex; statements of any size were cached; one event dated in the future turned off the live
   negentropy index; a snapshot could see half a write.
8. `clearDB()` could stop half way. A file that is no event store, or one restored from `sqlite3 .dump`,
   failed with a confusing error.

**Relay code**
1. **64 KB of bad values in a filter wrote a gigabyte of log**: a line per value, each with the whole filter.
2. **One exception stopped `IngestQueue` for good**: from the `verify` hook, or a timeout in the store.

**`ObservableEventStore` and its projections**: changes were announced out of order or not at all when
cancelled, refused events were announced, and a projection dropped events the store had kept.

**Filesystem store**
1. **A kind 5 from anyone wrote files outside the store.** An `e` tag of 64 characters was used as a path.
2. **An insert, replacement or vanish cut short stayed half done for good.** The event's own file is now
   written last, and the next open finishes the rest. No state is left half done by a kill, a full disk
   or an I/O error at any system call.
3. 86 CJK letters without a space made an event fail, and its retry said `duplicate`.
4. A blank search deleted everything; `ids` hid a `search`; a stranger's kind 5 could cancel the author's own.
5. A damaged file failed every query that met it; `since` and `until` opened every event; queries came back
   empty during a `scrub()`; two stores on one folder failed each other's inserts; empty folders piled up.

## Known limits

- `PRAGMA synchronous = OFF` stays the default.
- Four heavy REQs still hold all four readers, and the rest wait.
- Calling the store from inside its own callback or transaction hangs; so does `close()` from one.
- A `d` tag that starts with U+FEFF loses it, and shares an address with the one without.
- Tags on several values, one common and one rare, may start from the common one (up to 70 ms at 200k events).
- The filesystem store reads without a lock: a listing taken during a write may hold part of it. It syncs
  nothing. It keeps some differences from SQLite: a kind 5 blocks an id whatever its date, and still does
  after it is deleted by hand; `expiration` of 0 or less counts as none.
