# Tests into their modules

Status: in progress (2026-12-13), on `claude/ecstatic-johnson-dmufuh`. Follows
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
   `EventFactoryJitSizeTest`) and the doc samples (`docs/`, which compile the docs against the
   whole API).

Result before the move (1,354 files):

| Home | Test files | Test dependencies beyond its own |
| ---- | ---------: | -------------------------------- |
| nips | 409 | client, server, store, testing |
| core | 203 | testing |
| client | 167 | nips, server, testing |
| buzz | 130 | testing |
| experimental | 116 | testing |
| concord | 64 | testing |
| store | 63 | nips, testing |
| server | 47 | nips, testing |
| community | 35 | testing |
| cashu | 29 | testing |
| git | 19 | server, testing |
| testing (fixtures) | 17 | |
| umbrella (pinned) | 16 | |
| contextvm | 15 | |
| services | 13 | testing |
| androidsigner | 10 | |
| namecoin | 9 | |
| okhttp | 2 | client |

The shared fixtures: `TestResourceLoader` (expect and its seven actuals), `SignerUtils`,
`SyntheticEvents`, the in-process relay (`TestRelay`, `TestRelayExtensions`, `InProcessRelays`,
`RelayClientTest`, `SubscriptionTesting`), `FakeRelayClient`, and the SQLite store's `BaseDBTest`
and `AssertUtils`.

## Resources

A resource moves to the test source set of the module whose tests read it. The one read by
several modules, `nostr_vitor_startup_data.json.gz` (72 MB: core's Kite tests, nips' benchmarks,
store's large-DB test, the umbrella's dispatch benchmark), goes to `quartz/testing/resources/`, a
plain directory, not a source set, so no jar packs it. `TEST_RESOURCES_ROOT` becomes a list of
directories (the module's `src/commonTest/resources`, then the shared one), and
`TestResourceLoader` tries each, on the JVM and Android after the classpath. The device tests'
copies in `androidDeviceTest/resources` move with their tests.

## Build

The convention plugin (`quartz.kmp-module`) gives every module what only the umbrella had:

- test dependencies: the SQLite bundled driver (`nonWebTest`, JVM, Android host), OkHttp for
  `jvmAndroidTest`, secp256k1's JNI for the JVM and Android host tests;
- test task settings: a 4 GB heap, `TEST_RESOURCES_ROOT`, and the benchmark and golden system
  properties (`-PstageBench`, `-PkindGoldenWrite`, …) passed to every module's `jvmTest`;
- `withHostTest` and `withDeviceTest` for a module that has `src/androidHostTest` or
  `src/androidDeviceTest`, and the `appleTestFixtures` cinterop for one that has
  `src/nativeInterop/cinterop/appleTestFixtures.def` (namecoin's iOS tests).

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

To fill in after the move: test counts per target before and after, and the time of an
incremental `jvmTest` after a one-line change in `quartz-buzz` and in `quartz-core`.
