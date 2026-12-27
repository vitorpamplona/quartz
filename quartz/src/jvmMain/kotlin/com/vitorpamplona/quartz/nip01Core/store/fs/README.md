# File-Backed Event Store (`fs`)

A pure-filesystem `IEventStore` implementation. Each Nostr event is
written as a single JSON file under a sharded directory tree;
hardlinks form every secondary index, slot, and tombstone. No
database engine, no JNI, no schema migration — just `events/`,
`idx/`, `replaceable/`, `addressable/`, `tombstones/`.

JVM-only (uses `java.nio.file.Files.createLink` and
`FileChannel.lock`). For Android the SQLite store at
[`../sqlite`](../sqlite/README.md) is still the right choice; for the
JVM CLI (`amy`) and for human-inspectable scratch stores, this
implementation is the default.

## Why a filesystem store?

| Goal | Outcome |
|---|---|
| Human-inspectable | Every event is a JSON file. `ls`, `cat`, `jq`, `grep`, `find`, `rsync`, `git` all work directly. |
| Tolerant of external edits | Delete an event file by hand → store converges. Dangling `idx/` entries are skipped at read time and cleaned up by `compact()`. |
| No JNI / no JDBC | Runs on any JVM. The code is `expect`/`actual`-friendly so it could be ported to native. |
| Same `IEventStore` contract | Drop-in replacement for `EventStore` (SQLite). Same insert / query / delete / count semantics, same NIP support. |
| Filesystem primitives = invariants | Directory-entry uniqueness IS the `UNIQUE(kind,pubkey[,d])` constraint. `rename(2)` IS the atomic commit. Hardlink refcount IS the FK cascade. `flock(2)` IS the writer serialisation. |

The trade-off vs. SQLite: filtered queries are O(*directory listing
size*) instead of O(*log n*) and there's no cost-based query planner.
For tens-of-thousands of events on a single host this is fine; for a
full Amethyst-scale cache (hundreds of thousands of events with hot
queries) SQLite still wins.

## Feature parity with the SQLite store

Everything documented in [`../sqlite/README.md`](../sqlite/README.md):

| SQLite feature | This store |
|---|---|
| Insert + retrieve by Nostr filter | ✓ |
| Replaceable events (kinds 0, 3, 10000-19999) — newer wins, older blocked, NIP-01 lexical-id tiebreaker on equal `created_at` | ✓ via `replaceable/<kind>/<pubkey>.json` slot |
| Addressable events (kinds 30000-39999) — `(kind,pubkey,d)` uniqueness, same NIP-01 tiebreaker | ✓ via `addressable/<kind>/<pubkey>/<sha256(d)>.json` slot |
| Ephemeral events never stored | ✓ rejected pre-write |
| NIP-09 deletions — by id, by address (up to deletion's `created_at`), gift-wrap by `p`-tag, only the original author's deletions take effect, and a kind-5 against a kind-5 or kind-62 has no effect | ✓ via `tombstones/id/` and `tombstones/addr/` (each tombstone is a hardlink to the kind-5 event) |
| NIP-40 expirations — reject expired-on-insert, periodic sweep | ✓ via `idx/expires_at/` index + `deleteExpiredEvents()` |
| NIP-45 counts | ✓ same planner, just count results |
| NIP-50 full-text search — content tokenisation, AND of tokens | ✓ via `idx/fts/<token>/` |
| NIP-91 multi-tag AND | ✓ k-way intersection of `idx/tag/<name>/<hash>/` listings |
| NIP-62 right-to-vanish — cascade + block-future-insert | ✓ via `tombstones/vanish/<owner_hash>` (latest cutoff wins) |
| Immutable canonical (no UPDATE) | ✓ event files are write-once; only indexes/tombstones mutate |
| Transactions | ✓ `transaction { … }` holds the flock for the whole batch |

A parity test
([`FsParityTest`](../../../../../../jvmTest/kotlin/com/vitorpamplona/quartz/nip01Core/store/fs/FsParityTest.kt))
drives both this store and the SQLite reference with identical event
streams and asserts query results agree.

## On-disk layout

```
<root>/
├── .lock                                          # flock target (cross-process serialisation)
├── .seed                                          # 8 random bytes; salts every Murmur hash
├── .staging/                                      # tmp files awaiting atomic rename
│
├── events/<aa>/<bb>/<id>.json                     # canonical event; mtime = event.createdAt
│
├── idx/
│   ├── kind/<kind>/<ts>-<id>                      # hardlink → events/.../<id>.json
│   ├── author/<pubkey>/<ts>-<id>                  # hardlink
│   ├── owner/<owner_hex>/<ts>-<id>                # hardlink; recipient for GiftWrap
│   ├── tag/<name>/<value-or-_h_hash>/<ts>-<id>    # hardlink; single-letter tag names only
│   ├── expires_at/<exp>-<id>                      # hardlink; for NIP-40 sweep
│   └── fts/<token>/<ts>-<id>                      # hardlink; for NIP-50 search (`_x_<utf8 hex>` where the locale can't write the word)
│
├── replaceable/<kind>/<pubkey>.json               # hardlink to current winner (kinds 0,3,10000-19999)
├── addressable/<kind>/<pubkey>/<sha256(d)>.json   # hardlink to current winner (kinds 30000-39999)
│
└── tombstones/
    ├── id/<id>-<author>.json                      # hardlink to that author's kind-5 event for <id>
    ├── addr/<kind>/<pubkey>/<sha256(d)>.json      # hardlink to the kind-5 event for an address
    └── vanish/<owner_hex>.json                    # hardlink to the kind-62 event for an owner
```

### Filename conventions

- **Event files**: `<event_id>.json`, raw NIP-01 event JSON.
- **Sharding**: first 4 hex chars of the event id give the path
  `<aa>/<bb>/`, capping any one leaf directory at a few hundred
  entries even at million-event scale and piggybacking on ext4 htree
  / APFS B-tree / NTFS index for O(log n) lookup.
- **Index entry filenames**: `<padded_ts>-<id>` where `<padded_ts>`
  is the event's `created_at` left-padded to 10 digits. Lexicographic
  sort of a directory listing == chronological sort.
- **Hashes** (only when needed):
  - `sha256Hex(d-tag)` — collision-resistant, always used wherever the
    path IS the uniqueness constraint (addressable slots, address
    tombstones).
  - `idx/tag/<name>/<value-or-_h_hash>/` — for the tag indexes the
    directory name is the **raw tag value** when filesystem-safe
    (printable ASCII, no path separators or shell-hostile chars,
    ≤180 bytes). Otherwise it falls back to `_h_<hashHex(murmurLong)>`
    (16 hex chars after the sentinel). Pubkey p-tags, hex e-tags,
    ASCII hashtags, kind numbers, and geohashes all keep their raw
    values — `ls idx/tag/p/<your_pubkey>/` works directly. Emojis,
    URLs, free-form `alt` text, and `:`-bearing `a`-tags route through
    the `_h_` bucket so the filesystem stays portable.
  - `hashHex(murmurLong)` — 16 hex chars, used for owner-hash dirs
    and (after the `_h_` prefix) the hash bucket inside tag indexes.
- **mtime**: every canonical write does
  `Files.setLastModifiedTime(canonical, FileTime.from(event.createdAt, SECONDS))`
  so `ls -t`, `find -newermt`, `rsync -a` all behave naturally.

## Architecture

```
FsEventStore                ← orchestrator; implements IEventStore
├── FsLayout                ← path helpers + .seed file
├── FsLockManager           ← flock(.lock) with per-thread reentry
├── FsIndexer               ← link / unlink the idx/ + fts hardlinks for an event
├── FsSlots                 ← install / evict replaceable + addressable slots
├── FsTombstones            ← NIP-09 id / addr + NIP-62 vanish tombstones
├── FsQueryPlanner          ← pick driver index, stream candidates DESC by createdAt
└── FsSearchTokenizer       ← lowercase + Unicode-letter-or-digit split (≈ FTS5 unicode61)
```

Every mutating call (`insert`, `delete`, `transaction`,
`deleteExpiredEvents`, `scrub`, `compact`) acquires the flock once;
nested calls on the same thread re-enter for free. Reads take no
lock: one event is there whole or not at all, and a candidate that was
just unlinked is skipped. Reading a replaceable by its slot (kind and
author, plus `d` for addressables) gives the old or the new version;
a wider listing taken while one replaces the other may miss both.

The `IEventStore` API is `suspend`. The flock manager itself is
synchronous (`ReentrantLock` + `FileChannel.lock`); each suspend
public method just brackets its work in `lockManager.withWriteLock {
... }`, which is `inline` so suspend bodies pass through.

## Usage

### Initialisation

```kotlin
import com.vitorpamplona.quartz.nip01Core.store.fs.FsEventStore
import java.nio.file.Path

val store = FsEventStore(
    root = Path.of(System.getProperty("user.home"), ".amy", "events-store"),
    // optional NIP-62 relay scoping; null = only ALL_RELAYS vanish requests cascade
    relay = null,
)
```

The directory is created on first use. The `.seed` file (8 random
bytes) is generated atomically on first open and read on every
subsequent open — it salts every tag / owner hash, so it must persist
or every previously-written index entry becomes unreachable.

`FsEventStore` is `open` and exposes a `protected open fun now(): Long
= TimeUtils.now()`. Tests override it with a subclass to drive NIP-40
expiration at exact timestamps without relying on the wall clock; see
`FsExpirationTest.ClockedStore`.

### Insert

```kotlin
store.insert(event)
```

Pre-checks (in order, parity with the SQLite triggers):

1. **Ephemeral kinds** (20000-29999) — silently dropped.
2. **NIP-40 expiration** — rejected if `event.expiration() <= now`.
3. **NIP-09 / NIP-62 tombstones** — id-tombstone always blocks;
   address-tombstone blocks if `event.createdAt <= cutoff`; vanish
   tombstone blocks if `event.createdAt <= vanish.createdAt`.
4. **Replaceable / addressable slot** — blocks if existing slot's
   `createdAt >= event.createdAt`.

Then, in this order: writes the event to `.staging/`, hardlinks it from
every `idx/` tree, and links it at `events/`, which commits it. After
that come its effects: the slot is swapped and the old winner removed,
and a kind 5 or 62 is applied. The staged file goes last, so the next
open finds and finishes whatever was cut short, and undoes an event
that was never committed.

Everything a sender or a filter names (ids, pubkeys, tag names and
values, words) becomes one file name, hashed if it isn't safe as one:
none can point outside the store.

### Query

```kotlin
val notes = store.query<TextNoteEvent>(
    Filter(authors = listOf(pubKey), kinds = listOf(1), limit = 50),
)

// Streaming variant (no intermediate List)
store.query<TextNoteEvent>(filter) { event ->
    println(event.content)
}

// Multi-filter union (deduped by id)
store.query<Event>(listOf(filterA, filterB))
```

Driver selection:

| Filter contents | Driver |
|---|---|
| `search`           | `idx/fts/<token>/` intersection |
| `ids`              | direct canonical opens (mtime gives ordering) |
| `tags`/`tagsAll`   | `idx/tag/<name>/<hash>/` (first key wins; rest are post-filter) |
| `kinds`            | union of `idx/kind/<k>/` |
| `authors`          | union of `idx/author/<pk>/` |
| nothing            | full scan via every `idx/kind/<k>/` |

Whatever the driver picks, the orchestrator opens each candidate's
JSON and runs `Filter.match(event)` — so any driver is
correctness-safe; choice only affects how much we scan. `since` and
`until` are applied to the entry names, without opening the events.

### Count

```kotlin
val total = store.count(filter)
```

Same plan as `query`, just doesn't materialise events.

### Delete

```kotlin
store.delete(eventId)              // by id; returns 1 if removed, 0 otherwise
store.delete(filter)               // delete all matching
store.delete(listOf(filterA, ...)) // delete union
```

Unlinks the canonical, then every index hardlink, then the slot if this
event was the current winner.

### Transactions

```kotlin
store.transaction {
    insert(event1)
    insert(event2)
    insert(event3)
}
```

Holds the flock for the whole body. Inside the body each `insert()`
re-enters the lock for free. Exceptions propagate; events written
before the exception are kept (atomic-per-event, serialised across
writers — not all-or-nothing, since canonical files are individually
atomic).

### NIP-40 expiration sweep

```kotlin
store.deleteExpiredEvents()
```

Walks `idx/expires_at/`, deletes everything with `exp < now`. Run on
a timer (cron, scheduled coroutine) — every 15 minutes is a sane
default; matches the SQLite store's recommendation.

### Maintenance

```kotlin
store.scrub()    // rebuild every idx/ entry from the canonical events
store.compact()  // drop dangling idx/ entries (where canonical is gone) and empty directories
```

`scrub()` recovers from external edits, and from what older versions
left half written: it also leaves one version per address and applies
stored vanish requests again. Tombstones are left alone (one removed by
hand is treated as deliberate "un-forget"). It builds the new index
beside the old one, so queries keep working. `compact()` is cheap — never
opens an event JSON, only stats canonicals.

### Close

```kotlin
store.close()
```

Releases the flock channel. Reopen is free — the store is stateless
on disk; first action after open is finishing what `.staging/` still holds.

## Failure modes

The store is engineered to converge under the kinds of damage a
filesystem-backed cache will actually see:

| What happened | Effect |
|---|---|
| User deleted an event JSON | Dangling `idx/` entries are skipped at read time; `compact()` cleans them up. The event can be inserted again. |
| User deleted a slot file | Next insert at that `(kind, pubkey[, d])` wins unopposed; `scrub()` makes the slot again. |
| An event file is empty or damaged | It counts as not stored: queries skip it, and the event can be inserted again. |
| User deleted a tombstone | Enforcement stops for that target — treated as deliberate. |
| Killed mid-insert, replace, deletion or vanish | Finished, or undone, on next open. |
| Power cut | Nothing is fsynced: the last events may be lost or damaged (see above). |
| Two `amy` processes write at once | Cross-process flock serialises them. |
| Two threads in one process write at once | Same flock plus per-thread re-entry counter. |
| Disk fills up | Insert throws. An event not committed yet can be sent again; the effects of one that was are finished by the next insert of it, or the next open. |

## Testing

Tests live under
[`quartz/src/jvmTest/kotlin/.../store/fs/`](../../../../../../jvmTest/kotlin/com/vitorpamplona/quartz/nip01Core/store/fs/):

| File | Coverage |
|---|---|
| `FsEventStoreTest`   | round-trip, sharding, ephemeral, staging cleanup |
| `FsQueryTest`        | author / kind / tag drivers, tag OR / tagsAll AND, since/until, limit, count, reopen |
| `FsSlotsTest`        | replaceable + addressable winner / eviction / canonical-survives-via-slot |
| `FsDeletionTest`     | NIP-09 by id / address, block re-insert, cutoff semantics, non-author no-cascade |
| `FsExpirationTest`   | NIP-40 future / past / equal-now / sweep / non-positive |
| `FsVanishTest`       | NIP-62 cascade / block / strongest-cutoff-wins / per-relay scoping |
| `FsSearchTest`       | tokenizer behaviour, single-token / AND-of-tokens, ordering, reopen |
| `FsMaintenanceTest`  | flock, transaction commit + propagated exceptions, re-entrant lock, scrub, compact, concurrent inserts from multiple coroutines on `Dispatchers.IO` |
| `FsFaultTest`        | hostile names, writes cut short, damaged files, several stores on one folder, queries during a rebuild |
| `FsParityTest`       | drive both this store and SQLite with identical streams and assert results match |

```bash
./gradlew :quartz:jvmTest --tests "com.vitorpamplona.quartz.nip01Core.store.fs.*"
```

## Design notes & references

- Plan documents live in
  [`cli/plans/2026-04-24-file-event-store-*.md`](../../../../../../../../cli/plans/)
  (overview, pipelines, NIP-by-NIP).
- The CLI integration that makes this the source of truth for `amy`
  is documented under "Local event store — the source of truth" in
  [`cli/README.md`](../../../../../../../../cli/README.md).
- The SQLite reference implementation that this store achieves
  parity with: [`../sqlite/README.md`](../sqlite/README.md).
