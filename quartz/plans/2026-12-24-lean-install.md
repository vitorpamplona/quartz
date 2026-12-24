# Lean install: one library that R8 shrinks to the kinds an app uses

Status: in progress (2026-12-24). It replaces the Gradle module split for app size: the split
lives on `claude/ecstatic-johnson-dmufuh`, parked, until this plan's measurements say whether it
is still worth its cost (17 modules, three ABI dumps each).

## Why

An app that shows pictures with comments, reactions, reposts and zaps should ship only that part
of Quartz. Per-NIP Gradle modules would get there, but at the price of a module, a build file
and three ABI dumps per NIP, and of cutting every shared tag codec loose from the NIP that
defines it. R8 can do the cutting in the app's build instead, if nothing in Quartz pins code the
app never reaches.

An R8 experiment on the module-split branch (2026-12-24, an Instagram-like app on core and nips,
R8 full mode) measured how far that goes:

| | dex | Quartz code units |
|---|---|---|
| core + nips, not shrunk | 8.41 MB | 997,777 |
| as shipped | 308 KB | 26,983 |
| only the app's kinds installed | 257 KB (−16.5%) | 11,164 |
| also without the machinery kinds | 251 KB | 10,241 |

R8 already strips about 97% of Quartz. What it keeps today is every kind's constructor branch,
because the registry's default install names every module (and an Android keep rule pinned them).
The APK barely moves (5.7 MB in every variant): secp256k1's four `.so` files are 5.5 MB of it, which
App Bundles or ABI splits answer, not Quartz.

What was left in the lean variant, largest first:

1. kotlinx.serialization (about 17K code units, more than all of Quartz), pulled in only by kind 0's
   content: `JsonMapper.jsonInstance.decodeFromString(UserMetadata.serializer())`.
2. The machinery kinds (relay auth, gift wraps, zap requests…), about 6.5 KB.
3. `MetadataEvent.contactMetaData`'s parse-error log, which formats `toNostrUri()` and so keeps the
   NIP-19 encoder (about 1.4K units).
4. `NostrSignerSync.sign`'s private-zap branch (`Nip04`, `SharedKeyCache`), kept when the kind isn't
   a constant at the call site.

## Design

On `main` today Quartz is one Gradle module and every kind-indexed table is one big `when` or map
that names every class: `EventFactory` (2,931 lines), `KindNames`, `ContentFormats`,
`SearchableKinds`, `SubjectReferences`. Any one of them reached keeps every kind.

1. **A kind registry.** Every kind-indexed table becomes a view of `KindRegistry`, which
   `KindModule`s contribute to: the class a kind parses into, its probe, name, content format,
   searchable fields and subject references. `EventFactory`, `KindNames`, `ContentFormats`,
   `SearchableKinds` and `SubjectReferences` keep their public API and delegate. This is the
   registry from the split branch (`637b2a1`, with `a109449`, `0ae15ce`, `857432b`'s
   `KindRegistry.install`), minus discovery: one library needs no ServiceLoader, no class-name
   lookup and no consumer keep rule. Dispatch costs what `EventFactory`'s `when` costs today
   (measured, not assumed).
2. **One `KindModule` per protocol package.** `nip68Picture` has one, `nip22Comments` one,
   `marmot/mip02…` one: the unit a reader of the NIPs thinks in. `AllKinds` (in `kinds/`) lists
   every one and is what the registry installs by default, so nothing changes for an app that does
   nothing.
3. **An opt-out an R8 rule can see.** `KindAutoInstall.installsAllKinds()` and
   `installsMachineryKinds()`, two `@JvmStatic` functions that return `true`. An app that wants the
   lean build installs its modules at startup and adds to its R8 rules:

   ```
   -assumevalues class com.vitorpamplona.quartz.kinds.KindAutoInstall {
       public static boolean installsAllKinds() return false;
   }
   ```

   R8 then folds the default install away and keeps only the modules the app names. Without R8
   (debug builds, the JVM without ProGuard) the functions return `true` and everything is installed,
   which is always correct. A kind nobody installed parses as a plain `Event`, as an unknown kind
   does today. The machinery kinds are the ones Quartz's own client, relay and signer code needs as
   their classes; they stay installed unless the second function is assumed `false` too.
4. **The four leftovers above**, fixed where the fix is compatible: a hand-written reader for
   `UserMetadata` (only with a parity test against the kotlinx path over every fixture and a fuzz
   corpus), the log line logs the id, and private zaps get their own signing entry so the generic
   `sign()` stops branching into them.
5. **A shrink test in CI.** The experiment's app becomes `samples/r8-lean` (not published): it
   installs its kinds, is built with R8 in CI, and a script fails the job when a Quartz package
   outside an allow-list survives or the dex grows past a budget.
6. **Docs.** A "Lean Android install" section in `quartz/CLIENT.md` and the agent skill: the R8
   line, the install call, what an uninstalled kind does.

Everything here adds API; nothing changes behaviour for an app that doesn't opt in. It ships in a
2.x minor.

What it does not cover: iOS (`QuartzKit` exports the whole API, so the linker keeps it), and the
web (no R8; Kotlin/JS's dead-code elimination sees the same default install). JVM desktop apps get
the same result with ProGuard, which reads `-assumevalues` too.

## Steps

1. The registry on `main`, the golden test first (`KindRegistryGoldenTest` and
   `IndexableContentGoldenTest`, recorded against `main`'s tables before anything changes), then
   the per-package modules and `AllKinds`, then `KindAutoInstall`. A parse benchmark against
   `main`'s `EventFactory`.
2. The leftovers (independent of step 1).
3. `samples/r8-lean` and its CI job; the measurements in this plan.
4. Docs, the ABI dump, the release notes.
5. Decide on the module split with these numbers in hand. Commits on the split branch that fix
   2.x behaviour on their own (NIP-70 in the relay, the repost rule, the caching idiom, the
   deprecation fixes, the signer capabilities) can come to `main` as their own PRs either way.

## Steps 1, 3 and 4, as built (2026-12-24)

### The golden, first

`KindRegistryGoldenTest` (`kinds/`, jvmTest) records, for every kind 0–65535 and every kind
`KindNames` names, the class `EventFactory` builds for a tagless event, the probe's class, the
name and NIP, the content format, searchability, whether `SubjectReferences` reads it and
`isKnownKind`: 501 rows in `jvmTest/resources/kind-registry.golden`. `IndexableContentGoldenTest`
gained `search-fields.golden`, `SearchFieldExtractor.extract` of every searchable kind's sample
(223 rows). Both were committed passing on unchanged `main` and pass unchanged on the registry.

### Modules: one per package, named for it

165 modules. The unit is the protocol package: the top-level package under
`com.vitorpamplona.quartz` (`nip68Picture`, `drss`, `nip01Core`), except the families that hold
several protocols, whose second level is the unit: `experimental/`, `buzz/`, `marmot/`,
`openagents/`, `contextvm/`, `concord/`. Each module sits in its package and is named for its path:
every segment after `quartz`, capitalized, then `KindModule` (`nip68Picture.Nip68PictureKindModule`,
`buzz.stream.BuzzStreamKindModule`, `experimental.kanban.ExperimentalKanbanKindModule`,
`marmot.mip02Welcome.MarmotMip02WelcomeKindModule`, `nipXXPodcasting20.NipXXPodcasting20KindModule`).
A developer finds a package's module by typing the package name and `KindModule` beside it.
`…Kinds` would have read better, but `CvmKinds`, `LiveChessEventKinds`, `NutSeventeenKinds` and
`SearchableKinds` already exist as constant holders, and the suffix must not be ambiguous.
`KindModuleLayoutTest` checks the name, that a module builds only its own package's classes, that
it builds exactly the kinds it lists, and that no package has two.

`KindModule` is an abstract class, not an interface: with the interface, Kotlin copied its seven
default members into every module's class file, and the 165 classes were 920 KB (742 KB as
subclasses), all of which the default install loads.

Kinds two packages share keep `main`'s order through an owner and ordered claims: 30078 (NIP-78
owns; drss claims), 39005 (buzz/cwChannelWindow claims the `h`-tagged thread summary), 20001
(buzz/presence owns; experimental/bitchat claims a `g`-tagged geohash presence), 38000 (NIP-87
owns; ballots, then prediction markets claim), 30301 (experimental/kanban owns; walletScrutiny
claims), 30100/30102 (drss owns; llamagarden claims), 30054 (podcasting 2.0 owns; drss claims).

### The tables

`EventFactory.create`/`isKnownKind`/`probe`, `KindNames.names`, `ContentFormats.KINDS`,
`SearchableKinds.ALL`, `SubjectReferences.KINDS`/`of` and `SearchFieldExtractor`'s per-class
branches are views of `KindRegistry`; their public signatures are unchanged. The `when` of
`EventFactory` (2,931 lines), `KindNames`' map and `SearchFieldExtractor`'s 135 branches are gone.
`EventFactory.factories` still works (its writes hand over to the registry) and is deprecated
for `KindRegistry.install(kind, builder)`, removed in 3.0.0. `EventBuilder` became a `fun
interface` (source and binary compatible).

Other kind-indexed code that was checked and left alone:

- Kite's `readKnownType` and `KotlinSerializationMapper` dispatch on a Kotlin *type*
  (`T::class`), not a kind: they are codecs a caller asks for by class, so they keep only what the
  app reaches.
- `UnrecognizedShape` is a marker interface, no table.
- The `when (kind)`s in `RefTag`, `TrustNetworkBuilder`, Concord's folds, `RelayMembershipServer`
  and the store conformance suite name a few kinds their own engine handles; none names every
  class, so none pins a kind R8 could drop.

### The opt-out and the machinery kinds

`KindAutoInstall.installsAllKinds()` and `installsMachineryKinds()` (`@JvmStatic`, `true`) are what
the registry's `init` reads. The machinery kinds (`MachineryKinds`, nine modules) are those that
Quartz's client, relay, signer and store code tests for by class, found by grepping engine code for
`is`/`as` on event classes:

| Module | Kinds | Who needs the class |
|---|---|---|
| `Nip09DeletionsKindModule` | 5 | the stores apply deletions |
| `Nip42RelayAuthKindModule` | 22242 | the relay client; Kite and the kotlinx codec read `AUTH` into a `RelayAuthEvent` (a plain `Event` would be a `ClassCastException`) |
| `Nip46RemoteSignerKindModule` | 24133 | the remote signer and its bunker |
| `Nip57ZapsKindModule` | 9733, 9734, 9735 | the relay's inbox and payment policies; the signers' private-zap path |
| `Nip59GiftwrapKindModule` | 13, 1059, 21059 | the stores, the relay's inbox policy, the signers' unwrap |
| `Nip61NutzapsKindModule` | 9321, 10019 | the relay's payment policy |
| `Nip62RequestToVanishKindModule` | 62 | the stores |
| `NipB1Bolt12ZapsKindModule` | 9736, 9737, 10058 | the relay's payment policy |
| `NipBCOnchainZapsKindModule` | 8333 | the relay's payment policy |

The last three, and part of NIP-57's reason, are only the relay's `OwnerPayments` and
`OwnerInboxPolicy`: a client pays about 230 code units for those three. `quartz/consumer-rules.pro`
keeps only secp256k1's JNI and enum members, so it pins no kind and needed no change.

What an app that opts out has to know, in `CLIENT.md` › Lean Android install: an uninstalled kind
parses as a plain `Event`; code that tests a class sees it (a reaction to an uninstalled
addressable kind gets no `a` tag); `signer.sign(template)` casts to the template's class, so a kind
the app signs must be installed; engines that read their own kinds typed (NIP-66's reachability
store) need their package installed.

### Dispatch and startup

Interleaved runs of `KindDispatchBenchmark` (fresh JVM each, median of 15 samples per run), `main`
at `8b3bc5b` against the registry, on the shared 4-core container while other agents built (ns/op).
First with `KindModule` an interface, three runs each:

| | `main` | registry |
|---|---|---|
| `create`, 20k-event startup corpus | 79.7, 70.9, 83.0 | 60.1, 66.5, 74.6 |
| `create`, every named kind | 357.5, 477.6, 385.5 | 382.1, 386.0, 412.2 |
| JSON → Event, corpus | 970.5, 1501.0, 1044.9 | 876.7, 953.1, 1000.3 |

Then with `KindModule` an abstract class (as shipped), seven runs each, median [range]:

| | `main` | registry |
|---|---|---|
| `create`, corpus | 63.8 [59–95] | 93.9 [57–101] |
| `create`, every named kind | 365.2 [321–457] | 420.1 [372–636] |
| JSON → Event, corpus | 980.0 [901–1,080] | 966.7 [865–1,549] |

The ranges overlap in every row and the two series disagree on which side `create` alone falls,
so the dispatch is within this machine's noise; whole-event parsing, which is what an app pays,
is unchanged. A quiet machine would settle whether the abstract class's `create` costs a few ns
more than the interface's. `EventFactoryJitSizeTest` now also checks every module's methods stay
under HotSpot's JIT limit.

Startup is not free. `FirstParseBenchmark` in a fresh JVM: `main`'s first parse is 7–11 ms (it
loads `EventFactory`'s 74 KB companion). The registry's default install loads the 165 module
classes (176 classes in all): 16–22 ms once the modules became an abstract class (20–33 ms
before), then 5.5–6.5 ms for the first parse. So a JVM that installs everything pays about 12–15
ms once per process. Not measured on Android: ART verifies at install time and R8 can merge the
module classes, so it should be less there. If it matters, the fix is for the default install to
read every module's kinds from a table in `AllKinds` and load a module on the first event of its
kinds; that table would duplicate the modules' `kinds`, checked by a test.

### The shrink test

`samples/r8-lean` (Android app, never published, included unless Quartz is an included build)
parses kinds 20, 1111, 7, 6, 9735 and 0, reads their fields, verifies them, and signs a like with
`NostrSignerSync`. Its release build is R8 full mode, `-dontobfuscate`; AGP's `usage.txt` lists
what R8 removed. `-Pr8lean.default` builds the same app with no install call and no rule.
`tools/r8-lean/check.py` reads the APK's dex directly and groups Quartz's classes by package:

| | dex | classes | Quartz classes | Quartz code units |
|---|---|---|---|---|
| default (no install, no rule) | 419,152 B | 656 | 301 | 33,449 |
| lean (six modules, the rule) | 319,360 B (−24%) | 427 | 83 | 11,541 (−65%) |
| lean, also `installsMachineryKinds()` false | 315,712 B (−25%) | 415 | 71 | 10,784 (−68%) |

The APK is 10.7 MB either way: secp256k1's `.so` files.

The lean build keeps, besides its six packages and core: the machinery kinds (about 550 code
units), and the step 2 leftovers, `nip01Core/kotlinSerialization`, `nip19Bech32`, `nip04Dm` and
`nip44Encryption` (measured before those fixes merged). The CI job `shrink` (build.yml) builds the
lean release and runs `check.py`; it fails when a package outside
`tools/r8-lean/allowed-packages.txt` survives or the dex passes `budget.txt` (dex 335,000 bytes,
12,100 Quartz code units, about 5% over the measurement). Locally the release build took 44–50 s
once the library was compiled; on CI the job also compiles the library's Android variant, so expect
a few minutes (not yet timed on a runner).

### Left

- Lower `allowed-packages.txt` and `budget.txt` once step 2's fixes are on this branch.
- The lazy default install above, if JVM startup matters.
- Step 5: decide on the module split with these numbers.
