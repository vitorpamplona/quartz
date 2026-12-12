# Modular artifacts: a core and opt-in modules

Status: in progress (2026-12-12). Phase 1 (kind registry) and the measurements below are on
`claude/ecstatic-johnson-dmufuh`; later phases are tracked at the end.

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
| `quartz-nips` | core | Every other standard NIP's event classes, tags and pure helpers | ~119k |
| `quartz-store` | core, androidx.sqlite | `IEventStore` and its modules, the cache and projections, the SQLite store (`nonWebMain`), the file store (JVM), the conformance suite, negentropy's server-side index | ~11k |
| `quartz-client` | core, store, OkHttp (JVM/Android) | `NostrClient`, pool, accessories, sockets, the NIP-46 remote signer, NIP-77 sync manager, BLE mesh, relay-over-HTTP client | ~30k |
| `quartz-server` | core, store | The relay server engine and policies, NIP-11 builder, relay-over-HTTP handler | ~7k |
| `quartz-services` | core, nips, store, client, server | NIP-specific engines that need both event classes and an engine: NIP-66 relay monitor, NIP-85 trust-network index, NIP-34 GRASP push, NIP-43 and NIP-86 servers | ~5k |
| `quartz-cashu` | core, nips, client, kotlinx-serialization-cbor, libschnorr256k1-kotlin | NIP-60, NIP-61, NIP-87 | ~7k |
| `quartz-marmot`, `quartz-concord`, `quartz-buzz`, `quartz-contextvm`, `quartz-openagents` | core, nips (+ client, store, server where they use them) | Each protocol family | 3k–18k |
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
  module becomes `public` with `@InternalQuartzApi` (a `RequiresOptIn` at `ERROR` level, the
  `@InternalCoroutinesApi` pattern). It is in the dump but not in the supported API.
- **Behavior.** Every kind that parsed typed still parses typed in the umbrella:
  `KindRegistryGoldenTest` records, for all 65,536 kinds, the class `create` builds, the class
  `probe` answers, the name, content format, searchability and subject handling, and was recorded
  before any change.
- **Swift.** QuartzKit exports every module, so the Swift API stays one framework. Swift names come
  from simple class names, and ObjC export disambiguates collisions (`Tag`, `Tag_`) in module
  order. A module split can reorder that, so the Apple job compares the generated header with the
  previous release's before the split ships.

## The kind registry

The four tables become one registry that modules contribute to:

```kotlin no-compile
package com.vitorpamplona.quartz.kinds

/** One kind a module builds: how, and what is known about it. */
class KindSpec(
    val kind: Int,
    val build: EventBuilder,
    val name: KindName? = null,
    /** Null: the kind's default class. Set: this class only for tags it accepts, tried in order. */
    val accepts: ((TagArray) -> Boolean)? = null,
    /** This class answers EventFactory.probe(kind) even though it is tag-discriminated. */
    val probe: Boolean = accepts == null,
)

/** A module's kinds. One public class per Gradle module, discovered at startup. */
interface KindModule {
    val kinds: List<KindSpec>
    /** Kinds this module names without building (spec'd kinds no class covers yet). */
    val names: Map<Int, KindName> get() = emptyMap()
}

object KindRegistry {
    fun install(module: KindModule)
    fun create(id, pubKey, createdAt, kind, tags, content, sig): Event
    fun probe(kind: Int): Event
    val names: Map<Int, KindName>
    val searchable: IntSet          // derived: kinds whose probe is a SearchableEvent
    val contentFormats: Map<Int, ContentFormat>   // derived from each probe
}
```

- `EventFactory.create`, `probe` and `factories`, `KindNames.names`, `ContentFormats.KINDS` and
  `SearchableKinds.ALL` keep their signatures and read the registry. `SearchableKinds` and
  `ContentFormats` stop being hand-kept lists, which removes the class of bug their KDoc
  describes, where a class is searchable but unregistered.
- **Dispatch** is one `IntObjectMap` lookup to an entry holding the default builder and, for the
  ~15 shared kinds (30078, 38000, 30100–30104, 31985, ...), an array of `(accepts, build)` tried in
  order. It replaces a 2,891-line `when` that had to be split in four to stay under HotSpot's
  8,000-byte JIT limit.
- **Order is deterministic.** Modules install sorted by class name, and specs keep their
  declaration order. Two modules declaring a default for the same kind is an error the
  `allModulesInstallCleanly` test catches.
- **Discovery** is what keeps the umbrella's behavior without an init call:
  - JVM and Android: `ServiceLoader` on `KindModule`, each module listing its class in
    `META-INF/services`. kotlinx.coroutines finds `Dispatchers.Main` this way, and R8 rewrites
    the lookup to direct construction.
  - Native, JS and Wasm: each module has one `@EagerInitialization` top-level property that calls
    `KindRegistry.install`. Ktor registers its native and JS engines this way. The annotation is
    `@ExperimentalStdlibApi` and is documented as possibly going away, so `nativeTest` and
    `webTest` each assert that a module's kind parses typed with no explicit install. If Kotlin
    drops the annotation, the fallback is an explicit `Quartz.installAll()` in the umbrella, and
    the test says which.
  - Anyone can call `KindRegistry.install(myModule)` for app-defined kinds. `EventFactory.factories`
    keeps working as an alias.
- **Per-module, not per-package, specs.** Each Gradle module has one `<Module>Kinds.kt` (the
  catalogue's is the largest, at ~380 specs). Adding a kind means writing its class and adding one
  line there, which the nostr-expert skill's checklist names.

The other inversions in core:

| Back-edge | Inversion |
|---|---|
| `SearchFieldExtractor` (`when (event) is X`, 137 classes) | `SearchableEvent.indexableFields()` with the tiered default; each branch moves onto its class as an override. The `tiers`/`clean` helpers become public on `IndexableFields`. `IndexableContentGoldenTest` pins the output. |
| `SubjectReferences.of` (kind dispatch over NIP-32, 51, 85, Trusted Lists) | A `SubjectReferenceProvider` per kind in `KindSpec`; `KINDS` and `PEOPLE_LISTS` read the registry. |
| `KotlinSerializationMapper.fromJsonTo<T>` (public `inline`, names NIP-46, 47 and CLINK serializers) | The new body calls a non-inline `fromJsonTo(KClass, String)` that reads a serializer registry. Already-compiled callers keep their old inlined body, whose classes still exist through the umbrella. |
| `Kind.isRegular`/`isReplaceable` name `ContactListEvent.KIND` and `MetadataEvent.KIND` | The literals 3 and 0. |
| `tags/geohash/EventExt.kt` (NIP-22, 73), `nip04Dm/EncryptedDmEvent` (NIP-10, 17, inline metadata), `nip50Search/SearchRelayListEvent` (NIP-51 list base), `nip68Picture.PictureMeta`, `nipBC` Taproot, `nip17Dm/NIP17Factory` → remote signer, `nip29` → Buzz workspace labels, `server` → client sockets | Per file: move the small dependency down (the shared base or tag type), or move the extension up to the module that has both. `tools/modules/check.py` lists what is left. |

## Build

- **`build-logic/`**, a convention plugin `quartz.kmp-library`, holds what `quartz/build.gradle.kts`
  sets today for every target: JVM 21 with `-Xjdk-release=21`, the Android library (namespace
  `com.vitorpamplona.quartz.<module>`, consumer rules), iOS/macOS/Linux/JS/Wasm, the custom
  source-set tree, warnings-as-errors, ABI validation, Maven publishing, Magpie and
  `verifyKmpPurity`. Each module's script is its dependencies and nothing else.
- **Tests stay in `quartz/`** (the umbrella) in phase 2. It sees every module, so no test moves
  and none needs splitting. Moving a module's own tests next to it is a later, per-module step that
  buys per-module test runs.
- **`tools/modules/check.py`** is the migration tool: given the assignment in `modules.py`, it
  lists every reference from a file to a symbol in a module outside its module's dependency
  closure, before any file moves. Once the modules exist the compiler enforces the same rule,
  since each module's main code compiles alone.
- **Publishing**: `publishToNostr` and `publishAllPublicationsToMagpieLocalRepository` run for
  every module (the release workflow calls the root tasks). Magpie resolves the whole
  `com.vitorpamplona.quartz` group, so consumers need no new configuration.

## Measurements

The before numbers below were taken before any change (v2.36.0, `c630d17`, 4-core cloud container).
The after column is filled in when each phase lands, by the same scripts:
`tools/modules/buildbench.sh` and `KindDispatchBenchmark` (`-PkindBench=1`).

| | Before | After |
|---|---|---|
| `EventFactory.create`, 20k-event corpus | 95.8 ns/event | |
| `EventFactory.create`, all 493 named kinds | 406.4 ns/op | |
| JSON → Event, corpus | 1,047 ns/event | |
| JVM compile, no change | 1.0 s | |
| JVM compile after a public edit in `PollEvent.kt` (NIP-88) | 54.1 s | |
| JVM compile after a private edit in `Event.kt` | 52.7 s | |
| JVM compile after a public edit in `Event.kt` | 53.1 s | |
| Cold JVM compile (configuration and downloads included) | 3 min 49 s | |
| Linux Native klib, cold (toolchain already downloaded) | 111 s | |
| Linux Native klib after a public edit in `PollEvent.kt` | 52.6 s | |
| Linux Native klib after a private / public edit in `Event.kt` | 40.3 s / 37.2 s | |
| JVM jar | 17.9 MB | |
| Main code a core + client consumer compiles against | 333k lines (all) | |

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

## 3.0.0

What 2.x can't do without breaking:

- Move `NostrSigner`'s NIP-57 and NIP-BC methods to extension functions in their modules, so
  core loses zaps, PSBT and decoupled-key derivation.
- Move NIP-46 and NIP-47 messages and serializers out of core behind the serializer registry, and
  drop `KotlinSerializationMapper`'s hard-coded cases.
- Give graduated `experimental.*` packages (forks, NIPs-on-Nostr, NIP-82, ratings and zap-poll tags,
  decoupling) their NIP packages, and join each split package back into one module.
- Drop the `EventFactory.factories` alias in favor of `KindRegistry.install`.
