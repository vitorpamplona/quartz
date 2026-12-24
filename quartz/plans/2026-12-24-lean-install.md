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
2. The leftovers (independent of step 1). Done: [Step 2, as built](#step-2-as-built).
3. `samples/r8-lean` and its CI job; the measurements in this plan.
4. Docs, the ABI dump, the release notes.
5. Decide on the module split with these numbers in hand. Commits on the split branch that fix
   2.x behaviour on their own (NIP-70 in the relay, the repost rule, the caching idiom, the
   deprecation fixes, the signer capabilities) can come to `main` as their own PRs either way.

## Step 2, as built

Measured with R8 9.2 (`build-tools/37.0.0/lib/d8.jar`, full mode, `--min-api 26`) on one-class Java
apps against the JVM jar of `main`, whose `EventFactory` still names every kind: an app that
reaches it keeps every kind whatever this step does, so each leftover is measured in an app that
doesn't.

1. **The log line.** `contactMetaData()` and `contactMetadataJson()` log the event id; the NIP-19
   encoder no longer rides on reading a profile.
2. **Kind 0 without kotlinx.** `UserMetadataReader` (internal, `nip01Core/metadata/`) is a
   hand-written reader that follows kotlinx 1.13's lexer where it is looser than JSON (bare words,
   optional commas between fields, unknown values skipped by brackets alone, a 400-level nesting
   limit, raw control characters kept) and the three tolerant serializers field by field, down to
   `birthday`'s integers (kotlinx's `consumeNumericLiteral`, ported with its overflow checks).
   `contactMetaData()` uses it; `UserMetadata` keeps `@Serializable` and its API.
   - The parity test came first and was committed passing against the kotlinx path alone:
     `UserMetadataParityTest` (commonTest: every field and five non-fields with 187 values in
     five positions, 109 whole documents, nesting at 398 to 401 levels, 1 MB strings, every prefix
     of two profiles; 19,391 inputs) and `UserMetadataCaptureParityTest` (jvmTest: the startup
     capture's 3,885 kind-0 contents, 89,864 prefixes, 159,360 random edits). Against the reader:
     0 mismatches in ~272k inputs, with ~111k accepted and ~161k rejected by kotlinx. A reader
     with `bot` made case-sensitive fails it, so it does test the reader.
   - `UserMetadataReaderBenchmark` (JDK 25, the 3,885 contents, 477 chars on average): 1,430 ns
     a profile against kotlinx's 2,475 (1.73x), 1,757 bytes allocated against 2,527 (1.44x less).
   - R8, an app that builds a `MetadataEvent` and calls `contactMetaData()`: 240 KB of dex → 73 KB;
     kotlinx.serialization.json 11,355 code units → 0, the rest of kotlinx.serialization 6,341 →
     2,870, Quartz 7,015 → 1,796. What stays is kotlinx's own consumer rule
     (`kotlinx-serialization-common.pro`): any kept `@Serializable` class keeps its companion's
     `serializer()`, so `UserMetadata.serializer()`, its `$$serializer`, the tolerant serializers
     and serialization-core's descriptors and builtin serializers (Uuid, Instant, Duration) stay.
   - Writing kind 0 (`newUser`, `createNew`, `updateFromPast`) and `diffFrom` (through
     `contactMetadataJson()`) still use kotlinx's `JsonObject`; an app that only reads never
     reaches them. Nothing in Quartz serializes a `UserMetadata`.
3. **Private zaps.** The branch is kept in every app that calls `sign()`, not only when the kind
   isn't a constant: an app with one call site passing the constant 7 keeps it too, because the
   branch itself calls `sign()` again (`PrivateZapEvent.create` signs the kind-9733 copy), so R8
   never sees a single constant kind. No structure keeps today's behaviour and lets R8 drop it on
   its own: templates come off the wire too (a NIP-46 bunker's `sign_event`, NIP-5F), so the check
   must stay in `sign()`, and only the app knows that none of its templates is a private zap. So
   the opt-out is the same kind as `KindAutoInstall`'s: `PrivateZapAutoSign.signsPrivateZaps()`,
   a `@JvmStatic` function that returns `true`. An app that assumes it `false`

   ```
   -assumevalues class com.vitorpamplona.quartz.nip01Core.signers.PrivateZapAutoSign {
       public static boolean signsPrivateZaps() return false;
   }
   ```

   loses the branch: in the experiment app, Quartz 5,192 → 2,986 code units and 234 KB → 219 KB of
   dex, with `Nip04`, `SharedKeyCache` and `PrivateZapEncryption` gone. `sign()` of an unsigned
   private zap then throws `SignerExceptions.UnsupportedMethodException` (fail closed: it is never
   signed in the clear), and the app signs private zaps with `NostrSignerSync.signPrivateZapRequest`,
   new, which works either way. Without the rule nothing changes. The ABI dumps gain that
   function and `PrivateZapAutoSign`; nothing is removed.

Queued for 3.0.0:

- Drop `@Serializable` from `UserMetadata` and `Birthday` (and with it `TolerantStringSerializer`,
  `TolerantBooleanSerializer`, `BirthdayTolerantSerializer`, or move them), so kotlinx's consumer
  rule stops keeping serialization-core in apps that read profiles: the last 2.9K code units of
  leftover 1. It removes `Companion.serializer()` and `$serializer`, a break. Writing kind 0 can
  move to Kite's writer or keep `JsonObject`.
- Decide whether `sign()` stops signing private zaps. It needs a private-zap entry on `NostrSigner`
  first (an `open` member whose default calls `sign()`, overridden by `NostrSignerInternal` and
  forwarded by decorators such as `NostrSignerWithClientTag`), because apps sign through the
  abstract signer; then a 2.x minor where `sign()` logs a one-time warning when it takes the
  branch (a branch can't carry `@Deprecated`), and the release notes say so. 3.0.0 can then make
  `sign()` refuse an unsigned private zap always, and `PrivateZapAutoSign` goes. Until that entry
  exists, the R8 opt-out is the only way to the lean build.

