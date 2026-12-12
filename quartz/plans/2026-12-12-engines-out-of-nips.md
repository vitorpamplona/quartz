# Engines out of `quartz-nips`

Status: implemented, awaiting review (2026-12-12), on `claude/ecstatic-johnson-dmufuh`: four
new modules (`quartz-git`, `quartz-namecoin`, `quartz-androidsigner`, `quartz-okhttp`) and the core
trims. Follows
[2026-12-12-modular-artifacts.md](2026-12-12-modular-artifacts.md).

## Problem

AGENTS.md's rule for what Quartz holds is that every event class stays, so any client or relay
parses every kind typed, and a protocol's heavy engine does not. The first split put every
standard NIP in `quartz-nips`, engines included, so the catalogue a consumer adds to parse kinds
also brings:

- a git implementation (objects, packfiles, deltas, smart HTTP, push, a merge planner) for
  NIP-34, about 5.7k lines;
- a Namecoin resolver (ElectrumX, Namecoin Core RPC, and three iOS cinterops) for NIP-05, 4.8k
  lines;
- an OpenTimestamps verifier (calendars, a Bitcoin explorer) for NIP-03, 3.3k lines;
- NIP-55's Android external-signer client, 3.7k lines, the one reason `nips` depends on
  `androidx.core.ktx`;
- OkHttp on the JVM and Android, used only by those engines' transports and three small
  adapters (the NIP-05 fetcher, Esplora for NIP-BC, NIP-96's server info).

The client module has the same shape on a smaller scale: NIP-BE's Bluetooth mesh (2k lines,
Android only) sits in `quartz-client`.

## Goal

`quartz-nips` becomes the catalogue alone: event classes, tags, codecs and pure helpers, with no
OkHttp and no Android library, on every target. Each engine becomes an opt-in module that depends
on `nips`. No public declaration changes its fully-qualified name or signature, so the umbrella
and every compiled dependent keep working; `tools/modules/abi-union-check.py` checks each step.

A module costs about 0.15 s of configuration on every build, its API dumps, and one more Magpie
release event to approve. Each one below either takes a third-party or platform dependency off
`nips` or moves 3k+ lines of engine, which is the bar the first split's phase 5 set.

## Steps

| # | Module | Moves | Depends on | Status |
|---|---|---|---|---|
| 1 | `quartz-git` | `nip34Git/git/` and `nip34Git/merge/` from `nips`, `GraspPush.kt` from `services` | nips, client | Done |
| 2 | `quartz-namecoin` | Namecoin's transports (ElectrumX on the JVM, Android and iOS, Namecoin Core's RPC) and the three iOS cinterops; the resolver stays | nips | Done |
| 3 | (none) | The OpenTimestamps verifier stays in `nips` until 3.0; its OkHttp adapters go with step 5 | | Done |
| 4 | `quartz-androidsigner` | `nip55AndroidSigner/` from `nips`; NIP-BE's Bluetooth mesh stays in `client` | nips | Done |
| 5 | `quartz-okhttp` | The last OkHttp adapters: NIP-05's fetcher, Esplora, NIP-03's calendar and explorer | nips | Done |

Step 1 notes. `GraspPusher` publishes the signed state through `INostrClient` before it pushes,
so it needs `client`. It goes with the engine rather than leaving `services` to depend on `git`:
otherwise every consumer of NIP-85 or the relay monitor would ship a git implementation. The NIP-34
event classes, CI kinds included, stay in `nips`; nothing there references the engine.

Step 2 also closes a gap the first split opened. Linux can't build `nips`' iOS targets, because
of Namecoin's cinterops, so it can't build the iOS targets of any module above `nips` either.
The klib dumps of `cashu`, `concord`, `buzz`, `contextvm`, `community`, `services`, `git` and
`experimental` list no iOS targets (`// Targets: [js, linuxX64, macosArm64, wasmJs]`), where the
single dump before the split listed iOS for everything. Nothing fails, since no macOS job runs
`checkKotlinAbi`, but nothing records those modules' iOS API either. `abi-union-check.py`
compares declarations, not the targets each one is listed for, so it doesn't see this. With the
cinterops gone, `updateKotlinAbi` on Linux writes the iOS targets for every module again; after
step 2 every dump lists them.

Step 2's cut follows compatibility. `Nip05Client` takes Namecoin as a hook,
`namecoinResolverBuilder: (() -> NamecoinNameResolver)?`, so `nips` has to name the resolver's
class. On the JVM the parameter erases to `Function0` and a new type would still link, but the klib
signature names the type, and `nips` can't keep the old constructor as a hidden overload once the
type is in a module above it. `NamecoinNameResolver` has constructors, so it can't become an
interface either. So the resolver and what it reads through stay in `nips`: the record parsing,
`NamecoinImportResolver`, the backends and `IElectrumXClient`, about 2k lines of common Kotlin with
no I/O. The transports leave: `ElectrumXClient` (JVM and Android over `SSLSocket`, iOS over
Network.framework), `NamecoinCoreRpcClient` (OkHttp), the iOS connection factory and certificate
support, 2.8k lines, with the cinterops. Nothing in `nips` named them. The two pinned certificate
PEMs both clients read became `public` with `@InternalQuartzApi`. In 3.0 the hook can take an
interface and the resolver can follow its transports.

Moving the cinterops let Linux build `nips`' iOS targets, so its klib dump no longer needs iOS
blocks inferred from an old dump. Inferred blocks don't follow a moved class: step 1 had to delete
an iOS-only `GitTreeBuilder` block the inference left in `nips.klib.api`. The new module's own iOS
targets still can't be built on Linux, and it had no dump yet to infer from, so
`internalDumpKotlinAbi` refused it; its first `namecoin.klib.api` was seeded with the three
iOS-only blocks `nips.klib.api` held for `ElectrumXClient` and its route types.

Step 3 found that the verifier is part of the event class's API. `OtsEvent.verify(resolver:
OtsResolver)`, `verifyState(resolver)` and their companion forms take the resolver, and
`OtsResolver(explorer: BitcoinExplorer, calendar: RemoteCalendar)` exposes the engine as
`val ots: OpenTimestamps`. Moving `ots/` would move types those signatures name out from under
`nips`, which no hidden overload can keep linking. The engine is pure Kotlin
(`androidx.collection` only), so what it costs a consumer is lines, not a dependency. It stays
until 3.0, when `OtsEvent` can take an interface. Its three OkHttp adapters
(`nip03Timestamp/okhttp/`) name nothing `nips` needs, so they go with step 5.

Step 4: `quartz-androidsigner` holds NIP-55 alone, 47 files and 3.7k lines, and takes
`androidx.core.ktx` off `nips`, which now has no Android-only code. Its main code is all in
`androidMain`, so its other targets publish empty klibs and its JVM and klib dumps are empty
files. The umbrella depends on it with `api`, so `quartz` still brings it, but doesn't
`export` it into the XCFramework. NIP-BE's mesh stays in `client`: 1.5k of its lines are
common protocol code, and its 535-line Android transport uses only the SDK's
`android.bluetooth`, so moving it would take no dependency off `client`, and `quartz-androidsigner`
would then have to depend on `client`.

Step 5 can't put the adapters in `quartz-client`, which has OkHttp but doesn't depend on `nips`,
whose types they implement. So they get one small module, `quartz-okhttp`, above `nips`: NIP-05's
`OkHttpNip05Fetcher`, NIP-BC's `EsploraBackend` and `OkHttpEsploraTransport`, and NIP-03's
`OkHttpBitcoinExplorer`, `OkHttpCalendar` and `OkHttpOtsResolverBuilder`. Then `nips`'
`jvmAndroid` dependency block goes. Done: six files, all in `jvmAndroid`; `quartz-okhttp` takes
OkHttp as an `api` dependency, since `OkHttpNip05Fetcher`'s constructor names `OkHttpClient`.
`nips` now depends on `core` and the Compose annotation alone. NIP-96's `ServerInfoParser` stays: its JVM `actual` uses
`java.net.URI`, from the JDK, not OkHttp.

## Not split

- One module per NIP: the NIPs reference each other (comments, reactions, reposts, lists, zaps),
  and most are a few hundred to a few thousand lines. See the first plan's verdict.
- The client's accessories (10.6k lines): they are the client's API.
- `experimental`: nothing depends on it, and code leaves it when it graduates.
- secp256k1-kmp's JVM natives (8.8 MB for macOS, Linux and Windows, against `core`'s 2.3 MB):
  libsecp256k1 signs everything secret, so it stays. Which platforms a desktop app ships is the
  app's call; the POM lists each platform as its own dependency, so an app can exclude the ones
  it doesn't ship.

## Core trims

Three moves within existing modules, after step 5:

- NIP-47 Wallet Connect (3.9k lines) went from `core` to `nips`, and CLINK's messages and
  serializers (which `core` held for the same reason) back to `experimental`. `core` held them
  because `KotlinSerializationMapper`'s `toJson` and its public inline `fromJsonTo<T>()` were
  `when`s that named their classes. A `KindModule` now lists its non-event messages' codecs in
  `jsonCodecs` (`JsonCodec(type, serializer)`), installed with its kinds, and both functions fall
  back to the registry for any type `core` doesn't know (`KindRegistry.jsonCodec(type)`, exact
  class, for decoding; `jsonCodecOf(value)`, `isInstance`, for encoding). That is additive:
  the mapper's signatures are unchanged, and a dependent compiled against the old inline body
  still names classes that exist at the same FQNs once the umbrella is on its classpath. An app
  can register its own messages the same way. The NWC kinds moved from `CoreKindModule` to
  `NipsKindModule`.
- NIP-06 key derivation (2.4k lines, the BIP-39 word list) went to `nips`; only `cashu` uses it.
- The URL detector stays in `core`. `Rfc3986.parse` returns its `Url`, and `core`'s
  `RelayUrlNormalizer` and `ReferenceTag` (`r` tags, through `HttpUrlFormatter`) normalize URLs
  with it, so it is part of `core`'s API and runtime, not only `nips`' content parsing.

## Measurements

Main code from `git ls-tree` (every `.kt` under the module's `src/`); JVM jars from `jvmJar`.

| | Before | After step 1 | After step 5 | After the core trims |
|---|---|---|---|---|
| `nips` main code | 126.2k lines | 120.8k lines | 113.8k lines | 120.2k lines |
| `nips` JVM jar | 7.14 MB | 6.80 MB | 6.38 MB | 6.67 MB |
| `nips` runtime dependencies | `core`, OkHttp, `androidx.core.ktx` (Android) | same | `core` | `core` |
| `core` main code | 61.7k lines | 61.7k lines | 61.7k lines | 54.6k lines |
| `core` JVM jar | 2.24 MB | 2.24 MB | 2.24 MB | 1.89 MB |
| Modules (and Magpie release events, with the umbrella) | 12 (13) | 13 (14) | 16 (17) | 16 (17) |

The new modules: `quartz-git` 5.5k lines and a 0.34 MB jar, OkHttp on the JVM and Android;
`quartz-namecoin` 2.8k lines and 0.08 MB, OkHttp and three iOS cinterops; `quartz-androidsigner` 3.7k
lines and a 0.20 MB AAR, `androidx.core.ktx`; `quartz-okhttp` 0.5k lines and 0.03 MB, OkHttp.

What a consumer gets:

- `quartz-nips` is the catalogue on every target: no OkHttp, no Android library, no cinterop,
  so Linux builds and dumps its iOS targets. It grew back 6.4k lines in the trims, NIP-47 and
  NIP-06, which every consumer of `nips` already had through `core`.
- `quartz-core` alone, the smallest Nostr client (keys, events, signers, the wire), is 7.1k
  lines and 16% of its jar smaller, with no Wallet Connect or BIP-39 word list.
- The umbrella is unchanged in what it holds. Every step kept every declaration's FQN and
  signature: `abi-union-check.py` against the commit before each step found 0 problems, and the
  dumps only added (the `JsonCodec` hook).
- The cost is four more modules: about 0.6 s more configuration per build, four more dump sets,
  and four more release events to approve, 17 in all. Two of the four (`android`, `okhttp`) are
  small; they exist for the dependency they take off `nips`, not for their size.

Step 1 moved 35 files; no declaration changed its name or signature (`abi-union-check.py HEAD`:
6,393 JVM classes, 6,478 Android classes and 47,095 klib declarations, as before).
