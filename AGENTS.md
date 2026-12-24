# Quartz

Quartz is the Nostr protocol library behind [Amethyst](https://github.com/vitorpamplona/amethyst),
a Kotlin Multiplatform library for JVM, Android, iOS, macOS, Linux and the web (JS and Wasm), published as
`com.vitorpamplona.quartz:quartz` (the umbrella; `quartz-core`, `quartz-client`, … for one part) on Nostr + Blossom through [Magpie](https://github.com/vitorpamplona/magpie)
(Maven Central up to 2.18.0). It holds implementations of Nostr specifications and the
utilities to build on them: NIPs under `nipXX` packages, and whole non-NIP protocol families beside
them: `marmot/` (MLS over Nostr, `mipXX`: event classes, tags and content codecs only),
`contextvm/` (MCP over Nostr, `cepXX`), `concord/` (`cordXX`), `openagents/` (OpenAgents
NIP-CAP/NIP-EXT, `nipXxx`), `buzz/`, `drss/` (drss.io's reader), `llamagarden/` (llama.garden's model torrents), `openfumes/` (OpenFumes' gas and charging prices), `routstr/` (Routstr's AI-node
announcements). A new protocol over Nostr belongs here as a package. Every event class stays
here, so any client or relay parses and stores every kind typed; a protocol's heavy engine does
not. The MLS bindings' engines and clients are their own libraries,
[marmot-kmp](https://github.com/vitorpamplona/marmot-kmp) (Marmot) and
[cordn-kmp](https://github.com/vitorpamplona/cordn-kmp) (cordn, which has no event kinds), so
Quartz carries no MLS engine: nothing here may import `com.vitorpamplona.mls`. Both depend on
Quartz; Quartz must never depend on them.

The code lived in the Amethyst repo until it moved here, the same way the crypto primitives moved
to [crypto-kmp](https://github.com/vitorpamplona/crypto-kmp). Amethyst, its desktop app, the `amy`
CLI and the `geode` relay depend on the published artifact.

Canonical NIP specs live at <https://github.com/nostr-protocol/nips>; fetch `<NN>.md` from there
for a specific one (the `nostr-expert` skill shows how to map it to Quartz).

## Layout

- `quartz/<module>/`: the library, one Gradle module per artifact (`:quartz:<module>`, published
  as `quartz-<module>`), main code only, in `quartz/<module>/src/<sourceSet>/kotlin/com/vitorpamplona/quartz/…`.
  Packages keep their names across modules (`nip01Core` spans core, client, store and relay).
  The dependency graph (`tools/modules/modules.py` › `DEPS`, enforced by `tools/modules/check.py`):
  - `core`: events, tags, keys and signers, NIP-19/44, filters, relay commands and messages,
    socket interfaces, the kind registry; depends on nothing in Quartz. It holds a NIP if the signers,
    the relay protocol or `store`, `client` and `relay` use it (NIP-43's membership kinds and
    NIP-86's RPC are core's for that; NIP-46's messages, kind 24133 and URIs, which Kite reads and
    writes, too), plus the two kinds every app
    reads, kind 0 and NIP-65; other app kinds, follow lists among them, are `nips`':
    `quartz/plans/2026-12-13-core-is-the-machinery.md`.
  - `nips`, the catalogue: every other NIP's kinds, tags and codecs, plus the protocols that are
    only kinds (`marmot/`, `openagents/`, Cashu's NIP-60/61/87, the one-app protocols, the
    `experimental/` drafts); no OkHttp and no Android library. Kinds are never split by use case:
    a feed meets every kind.
  - Every other module is named for a user's job and holds that job's engines:
    `store` (the `IEventStore` contract, its conformance suite, NIP-77 sync), `store-sqlite` and
    `store-fs` (the SQLite and file system stores), `client` (`NostrClient`, relay pool,
    accessories, `CachingEventDecoder`'s dedup), `relay` (the relay engine, NIP-43 membership,
    NIP-86 management), `signer`
    (NIP-46's bunker, remote signer, its results and the messages' kotlinx codecs; NIP-55 in
    `androidMain`, the only `androidx` dependency; NIP-5F, NIP-49, NIP-06),
    `wallet` (NIP-47's client, service and URI; the Cashu mint client; NIP-BC's engines:
    addresses and BIP-21 URIs, the zap builder and `SilentPaymentBuilder`, the Esplora client and
    its OkHttp transport, the zap verifier), `monitor` (NIP-66's
    prober and reachability), `trust` (NIP-85's trust network, GrapeRank), `git` (NIP-34's git
    engine), `namecoin` (NIP-05 over Namecoin: `NamecoinNip05Resolver`, the
    `Nip05NameResolver` that `Nip05Client` takes, the ElectrumX protocol, backends and
    transports and Namecoin Core's, the only main code with cinterops; the resolver itself,
    `NamecoinNameResolver`, moves from `nips` at 3.0.0), `okhttp` (the OkHttp transports of
    `nips`' interfaces: NIP-05's fetcher, NIP-03's calendar and explorer),
    and the protocols `concord`, `buzz`, `contextvm`.
    A new engine goes in the module of its job, or a new one named for it, never in `nips`:
    `quartz/plans/2026-12-13-modules-by-use-case.md`,
    `quartz/plans/2026-12-12-engines-out-of-nips.md`.
  - Each module with kinds has a `kinds/<Name>KindModule.kt` (`nips` has six: its own,
    Marmot's, OpenAgents', Cashu's, the one-app protocols' (`Community`) and the drafts'
    (`Experimental`)): what `EventFactory`, `KindNames`, `ContentFormats`, NIP-50 search
    and `SubjectReferences` know of its kinds, installed through
    `KindRegistry` (by class name on the JVM, from core's `QUARTZ_KIND_MODULES`; ServiceLoader on
    Android; `@EagerInitialization` elsewhere, on Kotlin/JS only once code that runs references
    the module). A module never reaches into another's kinds; core
    asks the registry. A module with messages that aren't events registers their kotlinx codecs in
    its `KindModule`'s `jsonCodecs`, as `signer`'s (`SignerKindModule`, NIP-46's, with no kinds) and
    `nips`' (NIP-47's, CLINK's) do.
  - A declaration another module (or another module's tests) needs but users shouldn't call is
    `public` with `@InternalQuartzApi` (an opt-in error outside Quartz, left out of the ABI
    dumps), never a widened `internal`.
  - `build-logic/`: the `quartz.kmp-module` convention plugin every module applies (targets, the
    source-set tree below, compiler flags, ABI validation, publishing).
- `quartz/`: the umbrella, `com.vitorpamplona.quartz:quartz`. No main code: it depends on every
  module (`api`) and builds the `QuartzKit` XCFramework. Its tests (`quartz/src/<x>Test/`) are
  the ones that need every module installed: the kind registry's sweeps and goldens
  (`KindRegistryGoldenTest`, `SearchableKindsTest`, …) and the docs' samples.
- Tests live with the module they test, in `quartz/<module>/src/<x>Test/`, and run in its test
  tasks (`./gradlew jvmTest` still runs every one). `tools/modules/test_homes.py` names a test's
  module: its subject's (`FooTest.kt` tests `Foo.kt`), with test-only dependencies on modules
  that don't depend on it (`modules.py` › `TEST_DEPS`, each module's `commonTest` block); `core`'s
  tests take none and run with only `CoreKindModule` installed (`CoreAloneTest`). `check.py`
  fails on a test outside its module. The plan: `quartz/plans/2026-12-13-tests-into-modules.md`.
- `quartz/testing/`: the fixtures several modules' tests share, as main code every module's tests
  depend on, never published (`quartz.publish=false`): `TestResourceLoader`, the in-process test
  relay (`TestRelay`, `InProcessRelays`, `RelayClientTest`, `SyntheticEvents`, `preload`,
  `collectUntilEose`), `FakeRelayClient`. Relay-client tests run
  against the test relay, with no socket and no network; tests that need a real socket relay
  (Ktor) live in Amethyst's `geode` module. It depends on `core`, `store`, `store-sqlite`, `client`
  and `relay` only, which have no `KindModule`. A resource goes in its module's `src/<x>Test/resources`; one
  several modules read goes in `quartz/testing/resources/` (`TEST_RESOURCES_ROOT` lists both).
  - Source sets (every module has the same tree, from the convention plugin, and its tests
    mirror it): `commonMain`, with two branches that meet in `nativeMain`:
    - `nonWebMain` (every target but `js` and `wasmJs`: secp256k1-kmp and the SQLite store,
      `store-sqlite`'s `nip01Core/store/sqlite/`, which have no web build) above `jvmAndroid` (OkHttp; shared by
      `jvmMain` and `androidMain`) and `nativeMain`;
    - `nonJvmMain` (the pure-Kotlin actuals of every target without a JVM) above `nativeMain` and
      `linuxAndWebMain`, which is above `linuxMain` and `webMain` (`jsMain`, `wasmJsMain`: no
      threads that block, `ioDispatcher` is `Dispatchers.Default`, DEFLATE is the pure-Kotlin
      `utils/compression/`).
    - `nativeMain` is above `appleMain` (`iosMain`, `macosMain`) and `linuxMain`.
    Tests mirror them (`commonTest`, `nonWebTest`, which holds every test that needs the SQLite
    store, `nonJvmTest`, `webTest`, `jsTest`, `wasmJsTest`, `jvmAndroidTest`, `jvmTest`,
    `androidHostTest`, `androidDeviceTest`, `nativeTest`, `appleTest`, `iosTest`, `linuxTest`).
  - `quartz/README.md` (client architecture), `quartz/CLIENT.md` (API guide),
    `quartz/RELAY.md` (running a relay on quartz's server code).
  - The Kotlin blocks of the root `README.md`, `quartz/README.md`, `CLIENT.md`, `RELAY.md` and the
    agent skill (`SKILL.md`, `references/*.md`) are compiled: `DocSnippetsTest` (in
    `jvmAndroidTest/.../quartz/docs/`) fails unless each one appears, trimmed and contiguous, in a
    sample file of that `docs` package: one per doc (`ReadmeSamples.kt`, `AgentSkillSamples.kt`
    beside it; `ClientDocSamples.kt`, `RelayDocSamples.kt`, `ModuleReadmeSamples.kt` in `jvmTest`,
    whose classpath has Ktor; Android-only code in `androidHostTest/.../docs/`), with the block's
    imports among that file's. Change the sample first, run `spotlessApply`, then copy it into the
    doc; a block that no longer compiles is fixed to the current API, not the API to the doc. Mark
    a Gradle script block ```` ```kotlin build.gradle.kts ```` so the test skips it, and only a
    deliberate anti-pattern or code Quartz can't build (Compose UI) ```` ```kotlin no-compile ````.
  - `quartz/agent-skill/quartz/`: a skill for *other* projects that depend on Quartz (they copy
    it into their own skills folder; it isn't loaded here). Its `references/` hold the NIP-85 and
    search/store guides dependents need. Update it, and `quartz/CLIENT.md`, when the public API
    changes; `DocSnippetsTest` compiles the code in both, so add a block's code to its sample file.
  - `quartz/plans/`: design docs, `YYYY-MM-DD-<slug>.md`, each with a row in `plans/README.md`
    (the agent-config check enforces it); finished ones go to `plans/archive/`, row and all.
- `gradle/kmp-purity.gradle.kts`: the `verifyKmpPurity` task (JVM-only APIs in Apple-targeted
  source sets). Amethyst keeps the same file for `commons`/`commonsUI`: change both.

Crypto primitives (SHA, HMAC, HKDF, AES, ChaCha20, X25519, Ed25519, secure random) come from
crypto-kmp (`libs.crypto`, `com.vitorpamplona.crypto.*`). crypto-kmp, libschnorr256k1-kotlin and
negentropy-kmp are released on Nostr + Blossom: the Magpie settings plugin (`settings.gradle.kts`) resolves their
groups, and `gradle/magpie.lock` pins their release key and files. Commit the lock's changes with a
version bump; a lock failure means a key or a release changed, so ask before editing it. secp256k1
is libsecp256k1 through ACINQ's secp256k1-kmp (`Secp256k1Instance`, everything secret; only `nonWebMain`
imports it, behind the internal `utils/secp256k1/Secp256k1Backend`, whose pure-Kotlin
`KotlinSecp256k1Backend` is for targets it doesn't build for) and the
pure-Kotlin [libschnorr256k1-kotlin](https://github.com/vitorpamplona/libschnorr256k1-kotlin)
(`libs.schnorr256k1.kotlin`, `com.vitorpamplona.schnorr256k1.kotlin.Schnorr256k1`: Cashu's public
points, `Secp256k1InstanceKotlin`); benchmarks of both are in
[libschnorr256k1-bench](https://github.com/vitorpamplona/libschnorr256k1-bench). To change either
alongside quartz, build a local checkout: `./gradlew -PcryptoKmpDir=../crypto-kmp jvmTest`,
`-Pschnorr256k1KotlinDir=../libschnorr256k1-kotlin`.

## Rules

- **Protocol only.** No UI, no Compose UI, no app state. `@Immutable`/`@Stable` annotations are
  the only Compose dependency.
- **Event classes follow one layout**, `.claude/skills/nostr-expert/references/event-class-anatomy.md`
  (modelled on `nip88Polls/`): tag codecs under `tags/`, `TagArrayExt.kt` readers,
  `TagArrayBuilderExt.kt` writers, a companion `build()`, a semantic method for every `a`/`e`/`p`/`q`
  that the hint providers read through, and a decision on `SearchableEvent`. When you add or change
  a kind, bring what `.claude/skills/nostr-expert/scripts/event-pattern-audit.py <package>` lists
  in that package in line.
- **Reuse before writing.** Relay operations (fetch a set, fetch one, page past the relay cap,
  publish-and-confirm, NIP-45 count, NIP-77 sync) are `INostrClient` extension functions in
  `quartz/client/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/accessories/`
  (its `README.md` catalogs them). Because they're extensions they don't show up as members:
  grep that package before writing a new subscribe/collect loop.
- **Mechanism here, policy in the app.** If a second client, relay or store would write it the
  same way (tag codecs, a record's read-modify-write, url canonicalisation, auth verification,
  filter and search matching, store conformance), it lives in Quartz. Thresholds, what to
  publish, whose keys to trust and env vars stay in the app, and Quartz exposes a hook (a
  predicate, a callback, an open member) instead of a closed class. A private Quartz function a
  dependent had to copy is a bug report: make it public. Precedent:
  `quartz/plans/2026-10-29-local-relays-are-the-apps-call.md` (the parser can't know whose data
  it holds, so the dial decision went to the app as a predicate).
- `commonMain` and `commonTest` stay free of JVM-only APIs: the Linux, Apple and web targets compile
  them as common code. On the web, use `ioDispatcher` (not `Dispatchers.IO`), `runTest` (not
  `runBlocking`), `plusElement` to append one tag (`tags + tag` picks `Array<Any>` on Kotlin/JS),
  `getOrNull` where an index may be out of range (Kotlin/JS reads `undefined` instead of
  throwing), and regexes valid in a JS unicode-mode `RegExp`: escape every literal `]` and `}`, no
  `\A`, `\Z` or needless escapes such as `\:`, and `[ \t\n\x0B\f\r]` for an ASCII `\s` (JS's
  matches Unicode spaces too). A lone surrogate in a string literal compiles to `?` on Kotlin/JS:
  build one with `Char(0xD800)`. `verifyKmpPurity`, the metadata compiles and the macosArm64 compiles catch
  most of it on Linux; the Apple tests on macOS are the authoritative check. A macOS runner can
  take hours to start, so CI's `test-apple` job runs only on PRs that change Apple or native
  sources or the build, and every release runs the Apple tests before it tags. For `@Volatile` import `kotlin.concurrent.Volatile`;
  in tests use `assertTrue`, not `assert`.
- JVM target is 21: a dependency can't need a newer JVM than its users, so every dependency
  targets 21 or lower (crypto-kmp: 17, libschnorr256k1-kotlin: 21).
- Builds run on JDK 25 (CI, the release, cloud sessions, and Android Studio's bundled runtime), still
  for that JVM 21 target. The JVM target compiles with `-Xjdk-release=21`, so a call to an API newer
  than JDK 21 fails the build instead of a consumer's JVM; keep it.
- Releases follow semantic versioning, with breaking changes held back for a major release once
  or twice a year: see [Versioning](#versioning) before you remove, rename or change anything
  public.
- Commits: conventional commits (`feat:`, `fix:`, …). Never `--no-verify`.

## Verify, don't guess

Don't assert a diagnosis you haven't reproduced. If a claim is checkable in under a minute, check
it before stating it: write the failing case first, watch it fail, then explain.

## Build and test

Unqualified task names run in every module; `:quartz:<task>` is the umbrella,
`:quartz:core:<task>` one module (its tests too).

```bash
./gradlew installGitHook                        # git config core.hooksPath git-hooks: pre-commit (spotless), pre-push (checks + tests)
./gradlew spotlessApply
./gradlew jvmTest                               # every module's tests; also `./gradlew test`
./gradlew :quartz:nips:jvmTest --tests "com.vitorpamplona.quartz.nip52Calendar.*"
./gradlew verifyKmpPurity compileCommonMainKotlinMetadata compileAppleMainKotlinMetadata
./gradlew checkKotlinAbi                        # public API vs quartz/<module>/api/; updateKotlinAbi rewrites the dumps
./gradlew :quartz:nips:compileKotlinJvm         # one module
python3 tools/modules/check.py                  # no file reaches a module its module doesn't depend on; every test is in its module
python3 tools/modules/test_homes.py --files     # the module each test belongs in
./gradlew linuxX64Test                          # the whole suite on Linux Native (slow)
./gradlew jsNodeTest wasmJsNodeTest             # the suite on Node, minus the SQLite store's tests
./gradlew iosSimulatorArm64Test                 # macOS only
tools/bitcoind-regtest/run.sh                   # NIP-BC wallet transactions against Bitcoin Core on regtest
```

A new file goes in the lowest module whose dependencies cover what it imports; `check.py`
says which module each import needs. A new test goes in the module of the code it tests
(`test_homes.py --files` and `check.py` say where). A kind goes in its module's `KindModule`
(and a new `KindModule` is listed in its module's `META-INF/services` file and in core's
`QUARTZ_KIND_MODULES`, `KindModuleDiscovery.jvm.kt`; `KindModuleServicesTest` checks the two agree).

`testAndroidHostTest` (~6.8k tests: every module's common, nonWeb and `androidHostTest` tests on
the Android variant) is not run by `test`, the pre-push hook or CI. Run it explicitly when
touching relay-server or store code (`:quartz:relay:testAndroidHostTest`,
`:quartz:store-sqlite:testAndroidHostTest`).

Before pushing, the pre-push hook runs `spotlessCheck`, `verifyKmpPurity`, the common and Apple
metadata compiles, `compileAndroidHostTest` (it holds the Android README samples), `checkKotlinAbi`
and `jvmTest`, in every module, the same list as CI's `build` and `test-jvm` jobs (CI also runs the
regtest check). It runs only once
`installGitHook` has pointed git at `git-hooks/` (cloud setups do it for you); without it, run
`bash git-hooks/pre-push` yourself before pushing. It takes about 9 minutes in a 4-core cloud
container (most of it `jvmTest`), near or past a foreground tool call's time limit, so run the
push, or the hook by hand, as a background command. Compiler warnings are errors in every
compilation (the hook passes `-PwarningsAsErrors=true`); add `-PwarningsAsErrors=false` locally
while iterating.

A fresh cloud container (any agent) gets JDK 25, the Android SDK, proxy and TLS settings for
Gradle, the Gradle distribution and the git hooks from `QUARTZ_AGENT_SETUP=1
tools/agent-hooks/setup-env.sh`; Claude Code on the web runs it at session start. Use it as the
setup script of another agent's cloud environment. Kotlin/Native downloads its own toolchain on
first use (`~/.konan`).

## Dependency licensing

Before adding a third-party dependency, read its actual `LICENSE`/`COPYING` file or published
POM, not your memory. Quartz is MIT and ships inside apps.

- Permissive (MIT, Apache-2.0, BSD, ISC, MPL-2.0, zlib, …): OK.
- LGPL, or GPL/EPL with a linking or Classpath exception: WARN. Acceptable, but say so in your
  summary, and confirm the exception exists in the license text.
- Anything stricter (GPL/AGPL without a linking exception, SSPL, proprietary): STOP. Don't add it;
  surface it and require an explicit call-out in the PR description for a maintainer to decide.

## Kotlin style

- **Log through Quartz's `Log`** (`quartz/core/src/commonMain/kotlin/com/vitorpamplona/quartz/utils/Log.kt`),
  never `android.util.Log`. Interpolated messages use the lambda overload
  (`Log.d(TAG) { "…$x" }`) so they cost nothing below `Log.minLevel`; in a catch block pass the
  throwable (`Log.w(TAG, "…", e)`) instead of interpolating `${e.message}`.
- **Hot paths use raw arrays and the `fast*` operators.** Events carry `TagArray =
  Array<Array<String>>`, and the inline `fastForEach`, `fastAny`, `fastFirstOrNull`,
  `fastFirstNotNullOfOrNull`, … in `nip01Core/core/TagArray.kt` allocate no iterator,
  intermediate list or lambda object. Don't "modernize" them into stdlib collection calls; match
  the surrounding style.
- **Act on the `Boolean` from `File.delete()`, `mkdirs()`, `renameTo()`**: they fail by returning
  `false`. Throw if the step is required, else log.
- **Never write fully-qualified class names inline in function bodies**: import the class (use
  `import … as Alias` for a real collision). Comments, KDoc and string literals are exempt.
- **Never put raw invisible or bidirectional Unicode characters in source files**: write them as
  `\uXXXX` escapes (U+202A–U+202E, U+2066–U+2069, U+200E/U+200F, U+061C, U+200B–U+200D, U+FEFF,
  U+2060), even when the character is intentional test data. The one exception is U+200D inside a
  real emoji ZWJ sequence. The Edit tool may turn a typed `\uXXXX` back into the raw character;
  then replace it at byte level (`perl -CSD -pe 's/\x{202E}/\\u202E/g'`).

## Agent configuration (Claude Code + Codex)

Both agents read the same rules, skills, checks and environment setup, laid out like Amethyst's:

- **This file is the single source of rules.** Codex reads `AGENTS.md`; Claude Code reads
  `.claude/CLAUDE.md`, which imports it with `@../AGENTS.md` and adds only Claude-specific notes.
  Never write a rule in a `CLAUDE.md`.
- **Skills are written once**, in `.claude/skills/<name>/`, and symlinked from
  `.agents/skills/<name>`. Never copy a skill into `.agents/`. Here: `nostr-expert` (event
  classes, tags, NIP-19, NIP-44, mapping a NIP to Quartz), `event-store-semantics` (the
  `IEventStore` contract and NIP-50 search), `ngit-pr` (PRs on GitHub or as nostr proposals) and
  `release` (picking the version, the release workflow).
- **A skill's `description` is how both agents decide to load it.** Keep its concrete class
  names, paths and commands; 120–300 characters, strongest triggers first.
- **Shared checks and setup live in `tools/agent-hooks/`.** `.claude/settings.json` and
  `.codex/hooks.json` run the same pre-push scripts (spotless, agent config); `setup-env.sh`
  prepares a cloud container for any agent. CI runs `agent_config_check.py`, which also checks
  that every path, `<doc>.md › <Section>` and skill a skill cites exists, that the distributed
  skill's GitHub links point at real files, and that `quartz/plans/README.md` lists every plan.

## Versioning

[Semantic versioning](https://semver.org/) over Quartz's public API: every `public` declaration
in `quartz/`'s modules, except `@InternalQuartzApi` ones, in source and binary form (marmot-kmp, cordn-kmp and other libraries ship compiled
against it, so a signature they call must still exist at runtime), and the Swift API of
`QuartzKit`. On top of semver:

- **Majors are rare**: once or twice a year, planned in a tracking issue that lists what it
  removes. Amethyst pins a version, so a major needs a matching change there.
- **Minors are batched**: one goes out when a dependent needs the new API or a few weeks of
  features have piled up, not after each merged feature. Patches go out whenever a fix is needed.

The public API is dumped per module in `quartz/<module>/api/` (JVM, Android and one klib dump for
the native targets) and `checkKotlinAbi` (in `check`, the pre-push hook and CI) fails when the code no
longer matches it. After an intended API change, run `./gradlew updateKotlinAbi` and
commit the dumps with the change. Moving a file between modules moves its lines between dumps
without breaking anyone (same FQNs, and the umbrella depends on every module):
`tools/modules/abi-union-check.py <ref>` checks the union of the dumps against an earlier one. Read their diff: added lines are a minor, a removed or changed
line breaks compiled dependents and needs the deprecation path below. A declaration that shows up
in the dump by accident (a member left `public`) is API too: make it `internal` or `private`
before it ships.

Between majors, a breaking change ships as a deprecation:

- Add the new API beside the old one, make the old one delegate to it, and mark it
  `@Deprecated("Use X instead. Removed in 3.0.0.", ReplaceWith("X"))`, naming the next major.
  Spec deprecations (`@Deprecated("Replaced by NIP-22")`) stay until the spec drops the kind; only
  `Removed in <major>` queues a removal.
- Adding a parameter changes the JVM signature even with a default value: keep the old signature
  as a `@Deprecated(level = DeprecationLevel.HIDDEN)` overload so compiled dependents still link.
- A `typealias` keeps source but not binary compatibility, so a moved or renamed class keeps its
  old class (delegating or deprecated) until the major. A change with no compatible form waits:
  keep its PR open until the major's window.
- A deprecation ships in at least one minor before a major removes it. The major removes every
  `Removed in <that major>` declaration.
- Fixing behaviour to match the spec is a fix, not a break. A security fix with no compatible form
  may break the API in a minor or patch; its release notes say so.
- Conventional commits: `!` (`refactor!:`, `BREAKING CHANGE:`) marks a breaking commit and only
  lands for a major, so `git log --oneline v<last>..main` shows whether the next release can be a
  minor. A deprecation is a plain `feat:` or `refactor:`.

## Remotes and pull requests

The repo is on GitHub, `github.com/vitorpamplona/quartz`, which holds the canonical `main`, and on
nostr as a NIP-34 repository,
`nostr://npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z/relay.ngit.dev/quartz`: a
push to that remote goes to its GRASP git servers and to GitHub. A PR can go out either way: a
GitHub PR (`gh`), or a nostr proposal (`ngit`, a `pr/…` branch, reviewed on
[gitworkshop.dev](https://gitworkshop.dev/npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z/relay.ngit.dev/quartz)).
Remote names vary per clone, so identify them by URL. Open a PR only when the human you work for
asks, and before opening, revising or merging one by either path, use the `ngit-pr` skill.

## Releasing

Merge a PR that sets `VERSION_NAME=X.Y.Z` in `gradle.properties`; the `Release` workflow does the
rest. Never push the tag by hand: `Package.swift` must already name the release's XCFramework at
the tag. Picking the version from the commits and the `quartz/*/api/` diff, what the workflow does
and how to re-run its failed jobs: the `release` skill.
