# EventFactory, the kind registry, and registering a new kind

`EventFactory.create(id, pubKey, createdAt, kind, tags, content, sig)`
(`quartz/core/src/commonMain/kotlin/com/vitorpamplona/quartz/utils/EventFactory.kt`) turns a
parsed event into its typed `Event` subclass. Callers normally reach it through
`Event.fromJson(...)` or the relay message parser. It holds no kind table of its own: it asks
`KindRegistry` (`quartz/core/.../kinds/KindRegistry.kt`), and falls back to a plain `Event`.

The registry is built from one `KindModule` per Quartz module that has kinds
(`kinds/<Name>KindModule.kt`: `CoreKindModule`, `NipsKindModule`, `MarmotKindModule`,
`OpenAgentsKindModule`, `CashuKindModule`, `ConcordKindModule`, `BuzzKindModule`,
`ContextVmKindModule`, `CommunityKindModule`, `ExperimentalKindModule`). A module is installed when
its artifact is on the classpath: by class name on the JVM (core's `QUARTZ_KIND_MODULES` in
`quartz/core/src/jvmMain/kotlin/com/vitorpamplona/quartz/kinds/KindModuleDiscovery.jvm.kt`
names each one), `ServiceLoader` on Android (the module's
`jvmAndroid/resources/META-INF/services/com.vitorpamplona.quartz.kinds.KindModule` lists the
class; R8 turns it into direct construction), an `@EagerInitialization` hook elsewhere (`<Name>KindModuleHook.{js,wasmJs,native}.kt`).
On Kotlin/JS the hook runs only once the module's code loads, which takes code that references
the module: an app that parses its kinds without using its classes calls
`KindRegistry.install(BuzzKindModule())` (a second install is a no-op), and the umbrella's
`quartz/src/jsTest/kotlin/com/vitorpamplona/quartz/kinds/LoadEveryKindModule.js.kt` loads every
module for its sweeps. A kind whose module isn't installed parses as a plain `Event`. An app adds
its own module with `KindRegistry.install(module)`, or one kind with
`KindRegistry.install(kind, builder)` (an `EventBuilder`, a `fun interface`): a module's kind
keeps its class over an app's builder, and the first builder for a kind keeps it. The
deprecated `EventFactory.factories` map (removed in 3.0.0) still works: each write hands its
entries to the registry, below the single-kind installs. Both stand in the registry's page table
as a module would, so dispatch has no extra branch for them.

What a `KindModule` answers:

```kotlin no-compile
interface KindModule {
    val kinds: IntArray                       // the kinds it owns
    fun create(id, pubKey, createdAt, kind, tags, content, sig): Event?   // a `when (kind)` over them
    val claims: IntArray                      // kinds another module owns that it builds for some tags
    fun claim(...): Event?                    // its class when the tags are its shape, else null
    fun claimOrder(kind: Int): Int
    fun probe(kind: Int): Event?              // the class a kind answers as with no tags (shared kinds)
    fun indexableFields(event: Event): IndexableFields?   // NIP-50 field split for its searchable classes
    val subjectKinds: IntArray; fun subjects(event: Event): SubjectReferences?
    val names: Map<Int, KindName>             // KindNames' labels and NIPs
    val jsonCodecs: List<JsonCodec<*>>        // codecs of its non-event messages (NIP-47, CLINK)
}
```

What the registry derives instead of a hand-kept list: `SearchableKinds.ALL` is every kind whose
`probe` is a `SearchableEvent`; `ContentFormats.KINDS` is every kind whose `probe` declares a
`FormattedContentEvent.contentFormat()`; `KindNames` merges the modules' `names`.

`create` is a `when` per module. `NipsKindModule.create` is split into `createPart1..3` because one
`when` over all its kinds was past HotSpot's 8,000-byte JIT limit; add a kind to any part and keep
each under the test's 6,000-byte margin (`EventFactoryJitSizeTest` reads every installed module's
`create*`, `claim*`, `probe*` and `indexableFields`). Kinds other apps share pick their class from
tags and fall back to an `UnrecognizedKind…Event` (38000, 30301/30302, 30405/30406, 38384–38386,
30054, drss's 30100, 30101, 30102, 30104 and 31985); `probe(kind)` must answer as the primary class
for those. A kind every app writes its own way can split on one `d` instead: 30078 builds drss's
`DrssListenProgressAppDataEvent` for a `d` starting `drss-listen-progress:`, its
`DrssReadWriteListsEvent` for `d` = `read-write-lists` and the generic `AppSpecificDataEvent` for
the rest. Unknown kinds round-trip as plain `Event`.

## Adding a kind — the registrations

The full list, with the test that enforces each, is the table in `event-class-anatomy.md`. The
three that silently lose events when missed (two here, one in Amethyst):

1. **The class**, in its `nipXX…/` package (or `experimental/…`), in the module that owns the
   package: subclass `Event`, `BaseReplaceableEvent` or `BaseAddressableEvent` (see
   `event-hierarchy.md`), add `companion object { const val KIND = n; fun build(...) }`, tag codecs
   and builder extensions (see `tag-patterns.md`).
2. **That module's `KindModule`**: the kind in `kinds`, a branch in `create` (or a `claim` for a
   kind another module owns), and a `names` entry, which `KindNamesCoverageTest` requires. Then
   re-record `quartz/src/jvmTest/resources/kind-registry.golden`: `./gradlew :quartz:jvmTest --tests
   "*KindRegistryGoldenTest" -PkindGoldenWrite=<absolute path to the file>`. Its diff must show only
   your kind.
3. **Amethyst's `LocalCache` dispatch** (a separate repo, done after a Quartz release ships
   the kind; nothing in this repo can add it) — `justConsumeInnerInner` in
   Amethyst's [`EventCache.kt`](https://github.com/vitorpamplona/amethyst/blob/main/commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/model/cache/EventCache.kt)
   (`LocalCache` is `object LocalCache : EventCache()`). Without a branch the event hits the
   `else` and is dropped with only a `Log.w("Event Not Supported")` — including the
   account's own freshly signed copy. Add it next to a sibling of the same shape.

Then, if relevant: make it `SearchableEvent` (see `event-class-anatomy.md` › Searchable or
not), add it to the subscription filter that should fetch it, and add a test in
the kind's module, `quartz/<module>/src/commonTest/...`. Regenerate `nip-catalog.md` with `scripts/nip-catalog.py`.

`NipsKindModule.kt` is one large file most new kinds edit — expect merge conflicts and keep both
sides.
