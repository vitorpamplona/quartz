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
