# Tests into their modules

Status: implemented, awaiting review (2026-12-13), on `claude/ecstatic-johnson-dmufuh`. Follows
[2026-12-12-modular-artifacts.md](2026-12-12-modular-artifacts.md) and
[2026-12-12-engines-out-of-nips.md](2026-12-12-engines-out-of-nips.md).

## Problem

The split moved every main file into its module and left every test in the umbrella,
`quartz/src/<x>Test/`: 1,354 test files and 45 resource files. So:

- a module's own build checks nothing. `:quartz:nips:jvmTest` runs no test, and changing one
  line in `quartz-buzz` recompiles and reruns 6.8k tests across all 16 modules;
- a test can use any module, so nothing stops a store test from depending on a Buzz kind, or
  a core test from parsing a NIP-23 note. The module graph `tools/modules/check.py` enforces on
  main code has no counterpart for tests;
- a reader looking for `quartz-git`'s tests has to know they're in `quartz/src/jvmAndroidTest/`
  under `nip34Git/`.

## Goal

Each test lives in the module whose code it tests and runs in that module's test tasks, against
that module's dependencies and the fewest test-only additions. The umbrella keeps only the tests
that need every module installed. `./gradlew jvmTest` still runs everything, with the same
counts as before the move.

## Where a test goes

`tools/modules/test_homes.py` decides, from the symbol index (`symidx.py`) and `modules.py`:

1. A test's **need** is the set of modules of the main files it references, directly and through
   the test files it uses (helpers, fixtures, expect/actual pairs), to a fixpoint.
2. Its **home** is the module of its subject: `FooTest.kt` tests `Foo.kt`, and `rule_of` of that
   path names the module, as `RULES` does for main files. The home takes it if the home's own
   dependencies cover the need, or the rest can be added as test dependencies without a cycle
   (a test dependency of `store` on `nips` is fine; one of `nips` on `okhttp` isn't, since
   `okhttp` depends on `nips`).
3. `core` takes no test dependency on another library module: its tests run with only
   `CoreKindModule` installed (`CoreAloneTest` checks it). A core-package test that needs more
   goes to the lowest module that covers it.
4. A helper used by tests of a single home goes with them, whatever its package.
5. A helper used by tests of several homes is a **shared fixture**: no module sees another's test
   source set, so it goes to `quartz/testing`, a module whose *main* code is test fixtures. It
   isn't published, and it depends on `core`, `store`, `client` and `server` only: none of them
   has a `KindModule`, so depending on it installs no kinds in a module's tests.
6. **Pinned** to the umbrella: the tests that sweep or snapshot every kind (the registry tests,
   `KindRegistryGoldenTest`, `IndexableContentGoldenTest`, `SearchableKindsTest`,
   `ContentFormatsTest`, `KindNamesCoverageTest`, `KindDispatchBenchmark`,
   `EventFactoryJitSizeTest`, `UnrecognizedShapeTest`), core's mechanisms checked against
   several modules' kinds through the registry (`SubjectReferencesTest`,
   `EventSearchMatcherTest`), the Kite readers pinned against Jackson with every kind typed, the
   doc samples (`docs/`, which compile the docs against the whole API), and the iOS tests that
   use the umbrella's test cinterop (below).
7. A test that needs another module's kinds only at run time, through the registry, shows no
   import of it: `RUNTIME_NEEDS` adds the module (`IndexableFieldVisitorTest` needs nips'). They
   were found by running each module's tests alone: a core test that passed in the umbrella and
   failed in core.

Result (1,365 files: the 1,354 the first count saw, the root package's `TestResourceLoader`
actuals and `RandomInstanceTest` it missed, and two web files added below):

| Home | Test files | Test dependencies beyond its own and `testing` |
| ---- | ---------: | ---------------------------------------------- |
| nips | 410 | client, server, store |
| core | 196 | none (it runs alone) |
| client | 167 | nips, server |
| buzz | 130 | |
| experimental | 116 | |
| concord | 64 | |
| store | 63 | nips |
| server | 47 | nips |
| community | 35 | |
| cashu | 29 | |
| umbrella (pinned) | 27 | |
| git | 19 | server |
| testing (fixtures) | 17 | |
| contextvm | 15 | |
| services | 13 | |
| androidsigner | 10 | |
| namecoin | 5 | |
| okhttp | 2 | client |

The shared fixtures: `TestResourceLoader` (the expect and its actuals, the JVM's and Android's now
one `jvmAndroid` actual), `SignerUtils`, the Kite tests' `Pin`,
`SyntheticEvents`, the in-process relay (`TestRelay`, `TestRelayExtensions`, `InProcessRelays`,
`RelayClientTest`, `SubscriptionTesting`), `FakeRelayClient`, and the SQLite store's `BaseDBTest`
and `AssertUtils`, and the `android.util.Log` stand-in the Android host tests log through.

## Resources

A resource moves to the test source set of the module whose tests read it. The one read by
several modules, `nostr_vitor_startup_data.json.gz` (72 MB: core's Kite tests, nips' benchmarks,
store's large-DB test, the umbrella's dispatch benchmark), goes to `quartz/testing/resources/`, a
plain directory, not a source set, so no jar packs it. `TEST_RESOURCES_ROOT` becomes a list of
directories (the module's `src/commonTest/resources`, then the shared one), and
`TestResourceLoader` tries each, on the JVM and Android after the classpath. The device tests'
copies in `androidDeviceTest/resources` move with their tests.

## What the move found

Running each module's tests alone showed what the umbrella hid, since every test there ran with
every module installed and loaded:

- **Kinds reached only at run time.** Six core tests passed in the umbrella and failed in core:
  they build `Event`s of other modules' kinds and let the registry type them, so no import shows
  the need. `IndexableFieldVisitorTest` needs nips' kinds and moved there (`RUNTIME_NEEDS`).
  `UnrecognizedShapeTest`, `SubjectReferencesTest` and `EventSearchMatcherTest` check core's
  mechanisms against several modules' kinds, and the two Kite readers are pinned against Jackson
  with outcomes that name each event's typed class: those five are pinned to the umbrella.
- **Kotlin/JS loads a module only when running code references it**, and a module's
  `@EagerInitialization` kind hook runs when it loads. The umbrella's JS registry sweeps saw
  five of the ten `KindModule`s once its tests stopped referencing every module. It isn't a test
  artifact: an app on the web that depends on `quartz` and parses Buzz events without touching a
  Buzz class parses them as plain `Event`s, which `KindRegistry`'s KDoc said couldn't happen.
  The KDoc now says what does happen and what an app calls (`KindRegistry.install(BuzzKindModule())`,
  a no-op the second time); the umbrella's `jsTest` and `wasmJsTest` load every module before the
  sweeps (`LoadEveryKindModule`). Making the web install modules without a reference needs an
  entry point the app calls, which is new API: left for a decision.
- **The corpus off the classpath.** Nine benchmarks and pinned tests opened the 72 MB corpus
  with `getResourceAsStream`; they read it through `TestResourceLoader().openStream` now, which
  also looks in `quartz/testing/resources`.
- **Parallel native links.** Up to four modules link an optimized Linux test binary at once,
  and LLVM runs inside the Gradle daemon, outside its heap: the first `linuxX64Test` ran a 16 GB
  container out of memory. A build service in the convention lets one test binary link at a time.

## Build

The convention plugin (`quartz.kmp-module`) gives every module what only the umbrella had:

- test dependencies: the SQLite bundled driver (`nonWebTest`, JVM, Android host), OkHttp for
  `jvmAndroidTest`, secp256k1's JNI for the JVM and Android host tests;
- test task settings: a 4 GB heap, `TEST_RESOURCES_ROOT`, and the benchmark and golden system
  properties (`-PstageBench`, `-PkindGoldenWrite`, …) passed to every module's `jvmTest`;
- `withHostTest` for a module with tests (it runs the common and nonWeb tests on the Android
  variant, as the umbrella's host suite did) and `withDeviceTest` for one with
  `src/androidDeviceTest`;
- the `appleTestFixtures` cinterop for a module that has
  `src/nativeInterop/cinterop/appleTestFixtures.def`. Only the umbrella does: the cinterop reads
  Network and Security headers, which a Linux host doesn't have, so in a module with main code
  it would stop that module's iOS klibs from cross-compiling on Linux. The four namecoin iOS
  tests that use it (the loopback ElectrumX fixture, the Security identity) stay in the
  umbrella.

A module's test-only dependencies go in its own `build.gradle.kts`, in the source set that needs
them; `modules.py`'s `TEST_DEPS` lists the same, and `check.py` fails when a test reaches a
module outside its home's closure and `TEST_DEPS`, or when the two drift.

## Steps

1. The classifier, the fixtures module and the convention's test wiring.
2. Move the files (`test_homes.py --moves`, `git mv`), the resources and the cinterop; fix what
   doesn't compile in its new home.
3. Run every module's `jvmTest`, the Android host tests, `linuxX64Test`, `jsNodeTest`
   and `wasmJsNodeTest`, and compare each total with the counts before the move.
4. `check.py` enforces test placement; CI, the pre-push hook, AGENTS.md and the skills
   name the new test locations.

## Measurements

Test cases per target, before (every test in the umbrella, at `88833cf`) and after. Every case
that ran before still runs; the three new ones are core's `CoreAloneTest`. No failures either way.

| Target | Before | After |
| ------ | -----: | ----: |
| JVM (`jvmTest`) | 8,295 | 8,298 |
| Android host (`testAndroidHostTest`) | 6,842 | 6,845 |
| Linux Native (`linuxX64Test`) | 6,839 | 6,842 |
| JS (`jsNodeTest`) | 6,420 | 6,423 |
| Wasm (`wasmJsNodeTest`) | not run | not run |

Wasm's test runtime setup downloads yarn from `codeload.github.com`, which this container's
network refuses; the Wasm test compiles pass with warnings as errors.

An incremental `jvmTest` after a one-line change (a line added above `package`, so every class
of the file changes) in a 4-core cloud container, warm daemon and build cache, the tree
otherwise built:

| Change in | Before: tests run | Before: time | After: tests run | After: time |
| --------- | ----------------: | -----------: | ---------------: | ----------: |
| `quartz-buzz` (`buzz/ParseFailed.kt`) | 8,295 | 389 s | 1,315 | 23 s |
| `quartz-core` (`utils/StringUtils.kt`) | 8,295 | 392 s | 8,298 | 236 s |

A change in buzz used to recompile and rerun the whole suite, since every test was the
umbrella's; now it reruns buzz's tests and the umbrella's 27. A change in core still reruns
everything, as every module depends on it, but in 40% less time: the modules' test tasks run in
parallel where the umbrella's one task ran alone.
