# Modular artifacts: a core and opt-in modules

Status: implemented on `claude/ecstatic-johnson-dmufuh` (2026-12-12), all five phases, awaiting
review. Measurements below; what is left to decide is at the end of [Phases](#phases).

## Problem

Quartz ships as one artifact, `com.vitorpamplona.quartz:quartz`: 333k lines of main code, 115
top-level packages, an API dump of ~60k lines per platform. Every consumer takes all of it. A
signer app that needs NIP-01, NIP-19, NIP-44 and the relay client also links Cashu, chess, gas
prices, Git smart-HTTP, a relay server and SQLite. On Android, R8 strips some of that. The iOS
framework and the JS/Wasm bundles can't strip it, because every event class is reachable from
`EventFactory.create`.

What the code says today (measured on `c630d17`, v2.36.0):

- **One dependency cycle holds half the library.** With imports resolved to packages, 68 packages
  (167k lines, `nip01Core.*` included) form a single strongly connected component. `nip01Core`
  reaches out to NIP-02, 19, 22, 39, 57, 59, 68, 73, BC, three experimental packages and more. No
  package boundary can be drawn around a core without cutting it first.
- **Four registries hard-code every kind.** `utils/EventFactory.kt` (2,891 lines: a `when` over
  ~490 kinds, split in four to stay JIT-able), `kinds/KindNames.kt` (492 names),
  `kinds/ContentFormats.kt` and `nip50Search/SearchableKinds.kt` each name every class.
  `SearchableKinds` and `ContentFormats` are hand-written copies of what the classes declare,
  checked by tests that build all 65,536 kinds, because "there is no registry to walk" (their
  KDoc). `nip50Search/SearchFieldExtractor.kt` (`when (event) is X`) and
  `nip01Core/hints/SubjectReferences.kt` (a `when` on kind numbers for NIP-32, 51, 85 and Trusted
  Lists) are the same shape. With the module map below, four of these files hold 1,125 of the
  1,148 references from core files to symbols in modules above core.
- **The build doesn't scale with the change.** A private one-line edit anywhere recompiles the
  whole module: 53 s on JVM, whether the edit is in `PollEvent.kt` or `Event.kt` (4-core cloud
  container, warm daemon). The Kotlin/Native and web klibs are not incremental at all.

## Goals

1. A **core** artifact a library or small app can depend on alone: the event model, tags, keys and
   signers, encryption, the wire protocol and the kind registry, with no NIP catalogue, no relay
   engine and no store.
2. **Opt-in modules** for the NIP catalogue, the relay client, the relay server, the store, and
   each protocol family, with a dependency graph that is acyclic by construction and checked in CI.
3. **No break for anyone.** `com.vitorpamplona.quartz:quartz` keeps its coordinates and becomes
   the umbrella over every module, so Amethyst, amy, geode, marmot-kmp and cordn-kmp change
   nothing. Every class keeps its fully-qualified name, so code compiled against 2.36 links
   against the split artifacts. Parsing still returns the typed class for every kind the
   consumer's classpath holds.
4. Measurably better: smaller consumers, faster incremental builds, dispatch no slower.

Non-goals for 2.x: renaming packages, removing the `experimental` package name from graduated
code, or moving the zap and PSBT methods off `NostrSigner`. Each one changes FQNs or signatures and
waits for 3.0 (see [3.0.0](#300)).

## Modules

| Module (artifact) | Depends on | Holds | Lines |
|---|---|---|---|
| `quartz-core` | crypto-kmp, secp256k1-kmp, negentropy-kmp | `nip01Core` model (core, crypto, tags, signers, hints, metadata, diff, kite, kotlinSerialization), the relay wire protocol (`relay/commands`, `relay/filters`, `relay/normalizer`), `utils`, the kind registry (`kinds`), and the NIPs the protocol itself needs: 02, 04, 06, 09, 11 (model), 13, 19, 21, 31, 36, 39, 40, 42, 44, 45, 46 (messages and serializers), 47 (messages and serializers), 49, 50 (search contract and matcher), 59, 62, 65, 70, 77 (wire), 92, 98, lightning; plus what `NostrSigner`'s 2.x API names (NIP-57 zap request/private zap, NIP-BC PSBT, decoupled-key derivation) | ~61k |
| `quartz-nips` | core | Every other standard NIP's event classes, tags and pure helpers, and the two smallest families, Marmot and OpenAgents (each keeps its own `KindModule`) | ~126k |
| `quartz-store` | core, androidx.sqlite | `IEventStore` and its modules, the cache and projections, the SQLite store (`nonWebMain`), the file store (JVM), the conformance suite, negentropy's server-side index | ~11k |
| `quartz-client` | core, store, OkHttp (JVM/Android) | `NostrClient`, pool, accessories, sockets, the NIP-46 remote signer, NIP-77 sync manager, BLE mesh, relay-over-HTTP client | ~30k |
| `quartz-server` | core, store | The relay server engine and policies, NIP-11 builder, relay-over-HTTP handler | ~7k |
| `quartz-services` | core, nips, store, client, server | NIP-specific engines that need both event classes and an engine: NIP-66 relay monitor, NIP-85 trust-network index, NIP-34 GRASP push, NIP-43 and NIP-86 servers | ~5k |
| `quartz-cashu` | core, nips, client, kotlinx-serialization-cbor, libschnorr256k1-kotlin | NIP-60, NIP-61, NIP-87 | ~7k |
| `quartz-concord`, `quartz-buzz`, `quartz-contextvm` | core, nips (+ client, store, server where they use them) | Each protocol family | 5k–19k |
| `quartz-community` | core, nips, cashu | One-app protocols: drss, llamagarden, openfumes, routstr, cyberspace, Podcasting 2.0 | ~15k |
| `quartz-experimental` | everything above | `experimental/*` minus what graduated | ~35k |
| `quartz` (umbrella) | `api` on every module | No main code: the XCFramework, the full test suite, the doc samples | 0 |

Why these lines and not others:

- **Model, engines and catalogue are different axes.** A relay needs the model, every kind typed
  and the server; a signer needs the model and the client; a parser in a web worker needs only the
  model. Putting the relay client in core (its accessories are the most-used API) would force a
  socket stack on the third. The client is one `implementation` line away.
- **The NIP catalogue is one module, not one per NIP.** Event classes reference each other densely
  (NIP-17 headers carry an audio waveform tag, `TextNoteEvent` carries forks, NIP-29 scopes carry
  Buzz timelines); 100 modules would mean 100 cut lists, and Gradle's configuration cost grows
  with modules times targets (8 targets here). The families that are self-contained, carry their
  own dependencies (Cashu: CBOR, Schnorr) or are maintained apart (Marmot, Concord) get modules.
- **NIP-specific engines live above both sides** (`quartz-services`), so the event model never
  depends on a network or a store and the client never depends on the catalogue.
- **Split packages are allowed.** A package may have files in two modules (for example
  `nip57Zaps.ZapRequestEvent` in core, `nip57Zaps.LnZapEvent` in nips). JVM, Android, Native and
  JS resolve classes by FQN, not by artifact, so this is what keeps 2.x binary compatible. The
  module a file lives in is decided per file in `tools/modules/modules.py`, not per package.

## Compatibility contract

- **Coordinates.** `quartz` keeps its group, artifact and version line and `api`s every module.
  Its POM lists them, so Gradle, Maven and Magpie resolve them transitively.
- **FQNs.** Files move between Gradle modules and never between packages. The ABI dumps move with
  them: `quartz/api/` empties and each module gets `api/`. `tools/modules/abi-union-check.py`
  joins every module's dump and diffs it against the last release's single dump. The union must
  only gain lines, which is the same rule `checkKotlinAbi` enforces today for one module.
- **`internal` across modules.** A declaration that was `internal` and is now used from another
  module, or from the umbrella's tests, becomes `public` with `@InternalQuartzApi` (a
  `RequiresOptIn` at `ERROR` level, the `@InternalCoroutinesApi` pattern). The ABI dumps leave it
  out: it is not supported API. Quartz's modules opt in build-wide and ship at one version.
- **Behavior.** Every kind that parsed typed still parses typed in the umbrella:
  `KindRegistryGoldenTest` records, for all 65,536 kinds, the class `create` builds, the class
  `probe` answers, the name, content format, searchability and subject handling, and was recorded
  before any change.
- **Swift.** QuartzKit exports every module, so the Swift API stays one framework. Swift names come
  from simple class names, and ObjC export disambiguates collisions (`Tag`, `Tag_`) in module
  order. A module split can reorder that, so the Apple job compares the generated header with the
  previous release's before the split ships.

## The kind registry

The four tables became one registry that modules contribute to. Each Gradle module has one
`KindModule` (`kinds/<Module>KindModule.kt`), generated once from `EventFactory`'s table and kept
by hand since:

```kotlin no-compile
package com.vitorpamplona.quartz.kinds

interface KindModule {
    val kinds: IntArray                       // the kinds whose class this module owns
    val claims: IntArray                      // shared kinds it builds for some tags (30078, 38000, ...)
    fun claimOrder(kind: Int): Int            // among claimants: lower first, then class name
    fun create(id, pubKey, createdAt, kind, tags, content, sig): Event?   // a `when` over kinds
    fun claim(id, pubKey, createdAt, kind, tags, content, sig): Event?    // null: not its shape
    fun probe(kind: Int): Event?              // a tag-chosen kind's primary class
    fun indexableFields(event: Event): IndexableFields?   // its classes' NIP-50 fields
    val subjectKinds: IntArray                // the kinds whose subjects it reads
    fun subjects(event: Event): SubjectReferences?        // by kind, never by class
    val names: Map<Int, KindName>
}

object KindRegistry {
    fun install(module: KindModule)
    fun build(id, pubKey, createdAt, kind, tags, content, sig): Event?
    fun probe(kind: Int): Event?
    fun indexableFields(event: Event): IndexableFields?
    fun subjects(event: Event): SubjectReferences?
    val kinds: IntArray; val names: Map<Int, KindName>
    val searchableKinds: List<Int>; val contentFormats: Map<Int, ContentFormat>; val subjectKinds: Set<Int>
}
```

- `EventFactory.create`, `probe` and `factories`, `KindNames.names`, `ContentFormats.KINDS`,
  `SearchableKinds.ALL`, `SearchFieldExtractor.extract` and `SubjectReferences.of`/`KINDS` keep
  their signatures and read the registry. `SearchableKinds` and `ContentFormats` stopped being
  hand-kept lists, which removes the class of bug their KDoc described, where a class is
  searchable but unregistered.
- **Dispatch** is one lookup in a page table (a page of 16 slots per run of 16 kinds that has
  one) to the module that builds the kind; a shared kind's slot holds a dispatcher that tries the
  claimants in order, then the owner. `create` and `claim` are `when`s over the module's kinds, not one
  lambda per kind: ~500 lambdas would be ~500 synthetic classes under D8 and that many objects at
  startup. The catalogue's `when` stays split in three to stay under HotSpot's 8,000-byte JIT
  limit. Reads take no lock: `install` swaps an immutable snapshot.
- **Order is deterministic.** Modules install sorted by class name; a kind with two owners keeps
  the first and logs, and `KindRegistryTest` fails on it for Quartz's own modules.
- **Discovery** is what keeps the umbrella's behavior without an init call:
  - Android: `ServiceLoader` on `KindModule`, each module listing its class in
    `META-INF/services`. kotlinx.coroutines finds `Dispatchers.Main` this way, and R8 turns
    `ServiceLoader.load(X::class.java, X::class.java.classLoader).iterator()` into direct
    construction (only that shape: the loader's one use must be `iterator()`). Core's consumer
    rules keep every `KindModule`'s constructor for R8.
  - JVM: core's `QUARTZ_KIND_MODULES` names Quartz's modules, and the registry loads each one
    found by `Class.forName`. `ServiceLoader` opened every jar on the classpath to read its
    `META-INF/services`; a class lookup stops at the jar holding the class. A missing module costs
    one miss, which searches every jar, so a `quartz-core`-only app pays what `ServiceLoader` did.
    `KindModuleServicesTest` fails when the list and the services files disagree.
  - Native, JS and Wasm: each module has one `@EagerInitialization` top-level property that calls
    `KindRegistry.install`. Ktor registers its native and JS engines this way. The annotation is
    deprecated as "temporal migration assistance", so the hooks suppress that, and
    `KindRegistryTest` (common, so it runs on every target) fails if a module stops installing
    itself. If Kotlin drops the annotation, the fallback is an explicit install call in the
    umbrella.
  - Anyone can call `KindRegistry.install(myModule)` for app-defined kinds. `EventFactory.factories`
    keeps working beside it.

The other inversions in core:

| Back-edge | Inversion |
|---|---|
| `SearchFieldExtractor` (`when (event) is X`, 134 classes) | Each branch moved into its module's `KindModule.indexableFields`; the extractor asks the kind's claimants and owner, then every module, then falls back to the whole `indexableContent()`. The helpers (`tiers`, `clean`, ...) are `@InternalQuartzApi`. `IndexableContentGoldenTest` pins the output. |
| `SubjectReferences.of` (kind dispatch over NIP-32, 51, 85, Trusted Lists) | `KindModule.subjects`/`subjectKinds` in the NIPs and experimental modules; `KINDS` reads the registry, `PEOPLE_LISTS` became the literals 30000, 39089, 39092. |
| `KotlinSerializationMapper.fromJsonTo<T>` (public `inline`, names NIP-46, 47 and CLINK serializers) | Not inverted in 2.x: an inline body is compiled into callers, so the serializers it names (and CLINK's message classes) stay in core until 3.0. |
| `nip29.isGroupChatContent` named Buzz's timeline classes | `GroupChatTimelineContent`, a marker interface in NIP-29 that Buzz's 13 timeline kinds implement. |
| `NIP17Factory`: `signer is NostrSignerRemote` (client) | `NostrSigner.isRemote()`, open, `true` in `NostrSignerRemote` and forwarded by `NostrSignerWithClientTag` (which now paces a wrapped bunker too). |
| `deliverMessage`: sockets (core) tested for `BasicRelayClient`'s listener (client) | `UnguardedWebSocketListener`, an `@InternalQuartzApi` capability the client's listener implements. |
| `ZapRequestEvent` read the group through NIP-29's `groupId()` | It reads `GroupIdTag` itself; the tag codec moved to core. |
| `utils/okhttp` and the OkHttp NIP-11 fetcher in core | Moved to client, so core has no OkHttp; `NonPublicAddressException`, which NIP-05 catches, stays in core as its own file. |
| Everything else `check.py` listed | Small dependencies moved down whole (NIP-94 and zap-poll tag codecs, NIP-68 imeta helpers, NIP-57's base, CLINK's messages, `RejectionReason`, `HttpRelayCommand`) or extensions moved up (`geohash/EventExt.kt`, NIP-04's event, `SearchRelayListEvent`, NIP-54 inline metadata to nips). |

## Build

- **Layout**: the modules are `quartz/<module>/` (`quartz/core`, `quartz/nips`, ...), Gradle
  projects `:quartz:<module>`, artifacts `quartz-<module>`. `quartz/` stays the umbrella, so the
  test suite, the docs and `:quartz:jvmTest` keep their paths.
- **`build-logic/`**, a convention plugin `quartz.kmp-module`, holds what `quartz/build.gradle.kts`
  sets today for every target: JVM 21 with `-Xjdk-release=21`, the Android library (namespace
  `com.vitorpamplona.quartz.<module>`, consumer rules), iOS/macOS/Linux/JS/Wasm, the custom
  source-set tree, warnings-as-errors, ABI validation, Maven publishing, Magpie and
  `verifyKmpPurity`. Each module's script is its dependencies and nothing else.
- **Tests stay in `quartz/`** (the umbrella). It sees every module, so no test moves and none
  needs splitting. A test that reached an `internal` of a module now reaches an
  `@InternalQuartzApi` declaration. Each module can still hold tests of its own: `quartz-core`'s
  `CoreAloneTest` runs with nothing else on the classpath. Moving a module's tests next to it is a
  later, per-module step that buys per-module test runs.
- **`tools/modules/check.py`** is the migration tool: given the assignment in `modules.py`, it
  lists every reference from a file to a symbol in a module outside its module's dependency
  closure, before any file moves. Once the modules exist the compiler enforces the same rule,
  since each module's main code compiles alone.
- **Publishing**: `publishToNostr` and `publishAllPublicationsToMagpieLocalRepository` run for
  every module (the release workflow calls the root tasks). Magpie resolves the whole
  `com.vitorpamplona.quartz` group, so consumers need no new configuration.
  Each module is its own Magpie release event, so a release asks the bunker for 13 signatures
  instead of one.

### What the split turned up

- **Smart casts**: Kotlin won't smart-cast a public property declared in another module (it
  could change between compilations). 12 main-code sites (mostly `Filter.since`/`limit`/`kinds`
  read in client, store and server) and 94 test sites (15 files) now read the property into a
  local `val` or use `assertNotNull`/`assertIs`'s return value. External dependents already
  compiled under this rule; behaviour is unchanged.
- **Internals**: 156 declarations other modules or the umbrella's tests reached became
  `@InternalQuartzApi` (`tools/modules/expose.py` from the compiler's "it is internal" errors,
  then a review: it matches by name, and four hits were unrelated declarations of the same name,
  put back). Nested classes and companions of an excluded class are not excluded by the dump
  filter, so they carry the annotation too; two inline functions reach their class's state
  through `@PublishedApi internal`.
- **ABI**: the union of the module dumps (14, then 12) equals the old dump exactly (6,393 JVM
  classes, 6,478 Android classes, 47,095 klib declarations; `abi-union-check.py`). The umbrella has no
  main code, so no dump. Linux can't build the iOS targets of a module with cinterops (nips):
  its iOS-only declarations (ElectrumX) were copied into `nips.klib.api` from the old dump, and
  `keepLocallyUnsupportedTargets` keeps them.
- **Gradle**: nips' iOS cinterops are commonized, and the other native metadata jars read that
  output without declaring it, which Gradle rejects once a second module compiles against nips;
  nips' build script adds the dependency. `quartz/src/androidDeviceTest` needs OkHttp itself now.
- **Tools**: `check.py`'s index read `*/src`, which after the move is only the umbrella's tests;
  it reads `quartz/<module>/src` now and takes each file's module from where it lives.

## Measurements

Same 4-core cloud container throughout. "Before" is the last commit before the split (`e8e0e86`:
the kind registry, one module), re-measured beside the split so both columns share the machine's
state; the first table's original column is v2.36.0 (`c630d17`), from before any change. Scripts:
`tools/modules/buildbench.sh` (`compileKotlinJvm --no-build-cache`; before `:quartz:` only, after
every module) and `KindDispatchBenchmark` (`-PkindBench=1`).

**Builds**, medians of three, each edit compiled and reverted before the next one is timed:

| JVM compile | v2.36.0 | Before | After |
|---|---|---|---|
| No change | 1.0 s | 1.6 s | 3.8 s |
| Public edit in `PollEvent.kt` (NIP-88, a leaf) | 54.1 s | 109 s | 65 s |
| Private edit in `Event.kt` (core) | 52.7 s | 53 s | 17 s |
| Public edit in `Event.kt` (core) | 53.1 s | 59 s | 13 s |
| Cold (after `clean`) | 3 min 49 s | 134 s | 109 s |

The leaf edit is the first compile after the script restarts the Gradle daemon, so it runs on a
cold compiler in both columns; with a warm daemon it was 67 s before and 27 s after. A core edit
that doesn't touch what a dependent calls recompiles `quartz-core` alone now; before, it
recompiled the whole library. No change costs about 2 s more: fifteen projects to configure and
check (thirteen since `marmot` and `openagents` went into `nips`).

| Linux Native klib (`compileKotlinLinuxX64`, one run) | Before | After |
|---|---|---|
| Cold (toolchain downloaded) | 79 s | 67 s |
| Public edit in `PollEvent.kt` | 49 s | 27 s |
| Private / public edit in `Event.kt`* | 49 s / 39 s | 33 s / 29 s |

\* From the first version of `buildbench.sh`, which compiled a revert inside the next timing: the
private edit includes the leaf revert, the public edit the private one's.

**Consumers**, JVM jars:

| Depends on | Jars | Main code compiled against |
|---|---|---|
| `quartz` (everything, before and after) | 17.9 MB → 18.0 MB in 12 | 335k lines |
| `quartz-core` | 2.3 MB (13%) | 61.6k lines (18%) |
| `quartz-client` (core, store, client) | 4.2 MB (24%) | 98.3k lines (29%) |
| `quartz-client` + `quartz-nips` | 11.4 MB (63%) | 224.5k lines (67%) |

**Dispatch**, `KindDispatchBenchmark`, ns per op, the median of four interleaved runs per column
(the "After" of the split; the 2026-12-24 column is the fix below):

| | v2.36.0 | Before | After | 2026-12-24 |
|---|---|---|---|---|
| `EventFactory.create`, 20k-event corpus | 95.8 | ~125 | ~190 | 99.5 |
| `EventFactory.create`, all 493 named kinds | 406.4 | ~575 | ~430 | 643.5 |
| JSON → Event, corpus | 1,047 | ~950 | ~870 | 1,109.5 |

Runs of one column swing by 40%, so only the direction of a row means anything; the 2026-12-24
column is a median of ten runs on a busier machine, so compare it with the v2.36.0 and pre-fix
numbers measured beside it, below, not with the older columns.

What the split's ~190 ns was, found on 2026-12-24 with `-XX:+PrintInlining` and
`-Xlog:deoptimization`: not the lookup, but HotSpot throwing the compiled parser away while the
benchmark timed it. Three things did it:

- **`IntObjectMap.get` was a call.** At 344 bytes of bytecode it is past `FreqInlineSize` (325),
  so HotSpot reported "hot method too big" and every event paid a call into it.
- **`build` branched on the claimants.** The claimants loop runs zero times for nearly every kind.
  C2 compiled that as never taken, and the first claimed kind (an `unstable_if` trap at the
  loop's check) threw `build` and `EventFactory.create` back to tier 3, inside the timed window.
- **`KindRegistry.names` probed every kind.** The benchmark reads it to pick "every named kind",
  and building `Derived` also built one event of each of ~500 kinds for `searchableKinds` and
  `contentFormats`. That ran every module's `create` on kinds a parser rarely sees, so the big
  `when`s deoptimized too.

The fixes:

- The table is a page of 16 slots per run of 16 kinds that has one (4,096 page slots for kinds
  0–65535, a `HashMap` beyond; about 30 KB). A lookup is two array reads.
- A shared kind's slot holds a private `KindModule` that tries the claimants, then the owner, so
  `build` makes the same one call for every kind.
- `searchableKinds` and `contentFormats` are built apart from `names`, `kinds` and `subjects`, on
  first use.

A hash table with open addressing (Fibonacci hashing, at most half full, 8 KB) was tried first. It
inlines, but its probe loop is one more branch that different kinds take differently. The page
table replaced it in the same change as the claimants fix, so the two weren't timed apart. A dense array over every kind (88 KB) was tried before
the split shipped and didn't help.

Measured on 2026-12-24 on a 4-core container shared with two other agents' Gradle builds (load
average 1.6–25.6 during the runs, median 3.7). v2.36.0 (c630d17), the commit before this fix
(00b4b7f) and the fix ran interleaved in fresh JVMs, ten rounds. Each cell is the median, with
the range in brackets:

| | v2.36.0 | Before | After |
|---|---|---|---|
| `KindDispatchBenchmark`, `create`, corpus | 93.8 [83–135] | 250.2 [177–481] | 99.5 [71–258] |
| `KindDispatchBenchmark`, `create`, every named kind | 946 [582–1,318] | 803 [512–1,373] | 644 [567–1,173] |
| `KindDispatchBenchmark`, JSON → Event, corpus | 1,261 [783–2,342] | 1,178 [808–1,960] | 1,110 [877–1,578] |
| `EventFactory.create` in a plain loop, corpus, CPU ns (reps 6–15) | 72.8 [68–118] | 83.2 [63–107] | 74.5 [59–116] |
| the same, steady state (reps 30–40) | 59.9 [56–91] | 68.2 [62–102] | 65.2 [54–86] |

**Startup**, `FirstParseBenchmark` (`-PkindBench=1`, alone in a fresh test JVM), re-measured on
2026-12-23 after the use-case modules: v2.36.0's first parse took 8–10 ms. The registry's first
use took about 100 ms more, for two reasons. `NipsKindModule` built NIP-47's serializers when it
was constructed (about 50 ms). And `module::class`, with kotlin-reflect on the classpath (Ktor
brings it), started reflection's descriptors (about 60 ms). Both were fixed: the codecs are built
lazily, and the JVM keys modules by their Java class. That left 39–51 ms once per process.

On 2026-12-24 that remainder was taken apart. A class-load timeline showed where it went:

- **ServiceLoader** opened every jar on the classpath to read `META-INF/services`. The first
  `getResources` alone was 160–200 ms of wall time in a cold harness, and it grows with the
  classpath. On the JVM, core now names Quartz's modules (`QUARTZ_KIND_MODULES`) and loads each
  with `Class.forName`, which stops at the jar holding the class. A module that isn't there is
  one miss, a scan of every jar, so a `quartz-core`-only app pays what ServiceLoader did and the
  umbrella pays far less. `KindModuleServicesTest` fails if the list and the services files
  disagree, so the services files stay the source of truth and a module still installs itself by
  being on the classpath.
- **Android keeps ServiceLoader**, because R8 rewrites `ServiceLoader.load(X::class.java,
  X::class.java.classLoader)` into direct construction, but only when the loader's one use is
  `iterator()`. The old `.toList()` passed the loader on as an `Iterable`, so R8 left the scan in.
  This was checked by running R8 9.5.39 on the compiled class: the old shape still calls
  `ServiceLoader.load`, and the new one constructs the nine modules directly.
- **Setup loaded the stdlib's collection facades and androidx's collections.** One non-inline
  `listOf`, `plus`, `sortedWith` or `IntArray.sort` loads its whole facade: `ArraysKt` is a 726 KB
  class chain, about 7.5 ms cold, and `CollectionsKt` about 3 ms. androidx's `IntObjectMap` and
  `ScatterMap` classes were about 5 ms more. Setup now uses `ArrayList`, `HashMap` and a
  hand-written insertion sort for the few modules; sorting the kinds waits for the first
  `kinds` read.
- **`by lazy` spun a lambda class per module at construction.** Each module's `names`, and the
  catalogue's codecs, are now in a private holder `object`, built on first read.

The same day, interleaved in fresh JVMs, ten rounds, median and range, on the loaded machine
above:

| | v2.36.0 | Before | After |
|---|---|---|---|
| `FirstParseBenchmark`: registry set up | — | 60.8 [52–96] ms | 11.9 [9.6–25] ms |
| `FirstParseBenchmark`: first parse once it is | — | 10.6 [8.7–22] ms | 10.1 [8.5–19] ms |
| First parse in a fresh JUnit JVM, registry included, wall | 34.7 [18–48] ms | 110.3 [79–174] ms | 40.5 [28–62] ms |
| the same, CPU | 20.7 [18–30] ms | 95.5 [76–117] ms | 35.1 [27–46] ms |

v2.36.0 has no registry, so its first row is empty. Its first parse loads `EventFactory`'s one
`when` instead. The Android host JVM was not timed. `testAndroidHostTest` ran the registry's
tests on the ServiceLoader path, and R8's rewrite was checked as above.

Not measured here: the Wasm tests. `kotlinWasmToolingSetup` fetches from `codeload.github.com`,
which this container's proxy refuses; JS (6,417 tests), Linux Native (6,836) and JVM (8,291) ran.

## Phases

1. **Registry** (one module, no Gradle change): golden test first, then `KindRegistry`,
   `KindModule`s generated from the current tables, the six inversions. Ships alone as a minor:
   it removes the hand-kept tables and the 2,891-line `when`.
2. **Cuts**: the per-file moves and inversions until `check.py` reports zero.
3. **Modules**: `build-logic`, the module directories, files moved with `git mv` (history
   follows), discovery, per-module ABI dumps and the union check, publishing, QuartzKit exports.
4. **Docs and CI**: AGENTS.md › Layout, README install lines, CLIENT.md, the nostr-expert skill's
   paths, the release workflow, `check.py` in CI.
5. **Measure** the after column; a module that doesn't pay for itself is merged back.

Phase 5's verdict, module by module: `core`, `store`, `client` and `server` are the boundaries a
small consumer stops at (a client needs no relay engine, a relay no `NostrClient`), and `nips` is
the catalogue most consumers add. The protocol families are what those consumers leave out. Two
didn't pay: `marmot` (3.4k lines, 0.15 MB) and `openagents` (1.6k lines, 0.16 MB) each cost a
Gradle project (about 0.15 s of every build) and a release event, and saved a consumer little.
Both went into `nips` before the first release, so no published coordinate changed. Each keeps
its package and its own `KindModule` (`nips` lists three in its ServiceLoader file), so either
can move back out whole if it grows.

## 3.0.0

What 2.x can't do without breaking:

- Move `NostrSigner`'s NIP-57 and NIP-BC methods to extension functions in their modules, so
  core loses zaps, PSBT and decoupled-key derivation.
- Move NIP-46 and NIP-47 messages and serializers out of core behind the serializer registry, and
  drop `KotlinSerializationMapper`'s hard-coded cases.
- Give graduated `experimental.*` packages (forks, NIPs-on-Nostr, NIP-82, ratings and zap-poll tags,
  decoupling) their NIP packages, and join each split package back into one module.
- Drop the `EventFactory.factories` alias in favor of `KindRegistry.install`.
