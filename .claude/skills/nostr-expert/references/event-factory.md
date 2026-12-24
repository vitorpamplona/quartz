# EventFactory, KindModules and registering a new kind

`quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/utils/EventFactory.kt` turns a
parsed `(id, pubKey, createdAt, kind, tags, content, sig)` into the typed `Event`
subclass. Callers normally reach it through `Event.fromJson(...)` or the relay message
parser. It is a view of `kinds/KindRegistry.kt`, which holds the installed `KindModule`s:

```kotlin
class EventFactory {
    companion object {
        fun <T : Event> create(id, pubKey, createdAt, kind, tags, content, sig): T =
            (KindRegistry.build(id, pubKey, createdAt, kind, tags, content, sig)   // the kind's module
                ?: Event(id, pubKey, createdAt, kind, tags, content, sig)) as T

        fun isKnownKind(kind: Int): Boolean   // an installed module builds it?
        fun probe(kind: Int): Event           // a tagless instance, used by the stores' searchable checks
    }
}
```

## One `KindModule` per package

Every protocol package with kinds has one module, in the package, named for it:
`nip68Picture/Nip68PictureKindModule.kt`, `buzz/stream/BuzzStreamKindModule.kt`,
`marmot/mip02Welcome/MarmotMip02WelcomeKindModule.kt` (every path segment after `quartz`,
capitalized, then `KindModule`; `KindModuleLayoutTest` checks the name and that it builds only
its package's classes). It is an `object` holding everything kind-indexed about the package:

- `kinds` and `create`: a `when (kind)` over the package's kinds, each branch the constructor;
- `probe`: for a kind whose class is chosen by tags, the primary class a tagless probe answers as;
- `claims`, `claimOrder` and `claim`: kinds another package owns where this one builds its class
  for its shape (drss claims 30078, 30054, 30100 and 30102; the owner's `create` is the fallback);
- `indexableFields`: the NIP-50 tiers of its searchable classes, through `SearchFieldExtractor`'s
  `tiers` helpers;
- `subjectKinds` and `subjects`: what `SubjectReferences` reads, for the pointer kinds;
- `names`: each kind's `KindName` for `KindNames`.

Nothing else in Quartz may name a kind's class in a kind-indexed table: `KindNames`,
`ContentFormats`, `SearchableKinds`, `SubjectReferences` and `SearchFieldExtractor` are views of
the registry. That is what lets R8 drop every module an app doesn't install (the lean install,
`quartz/CLIENT.md`'s "Lean Android install"). `kinds/AllKinds.kt` lists every module and is what
the registry installs by default; `kinds/MachineryKinds.kt` lists the ones Quartz's own client,
relay, signer and store code needs typed.

Kinds other apps share pick their class from tags and fall back to an `UnrecognizedKind…Event`
(38000, 30301/30302, 30405/30406, 38384–38386, 30054, drss's 30100, 30101, 30102, 30104 and
31985); the owner's `probe(kind)` must answer as the primary class for those. A kind every app
writes its own way can split on one `d` instead: 30078 builds drss's
`DrssListenProgressAppDataEvent` for a `d` starting `drss-listen-progress:`, its
`DrssReadWriteListsEvent` for `d` = `read-write-lists` (drss's claim) and the generic
`AppSpecificDataEvent` for the rest (NIP-78's module, the owner). Unknown kinds round-trip as
plain `Event`. An app adds its own kinds with a `KindModule` of its own or
`KindRegistry.install(kind) { id, pubKey, createdAt, tags, content, sig -> … }`;
`EventFactory.factories` is deprecated.

## Adding a kind — the registrations

The full list, with the test that enforces each, is the table in `event-class-anatomy.md`. The
three that silently lose events when missed (two here, one in Amethyst):

1. **The class**, in its `nipXX…/` package (or `experimental/…`): subclass `Event`,
   `BaseReplaceableEvent` or `BaseAddressableEvent` (see `event-hierarchy.md`), add
   `companion object { const val KIND = n; fun build(...) }`, tag codecs and builder
   extensions (see `tag-patterns.md`).
2. **The package's `KindModule`**: the kind in `kinds`, a branch in `create`, and a `names`
   entry (`KindNamesCoverageTest` requires one), or the kind parses as plain `Event`. A package's
   first kind gets a new module, written like its neighbours', and a line in `kinds/AllKinds.kt`
   (`KindRegistryTest` and `KindModuleLayoutTest` check both). Re-record
   `jvmTest/resources/kind-registry.golden` (delete it, run `KindRegistryGoldenTest`) and check
   the diff shows only your kind.
3. **Amethyst's `LocalCache` dispatch** (a separate repo, done after a Quartz release ships
   the kind; nothing in this repo can add it) — `justConsumeInnerInner` in
   Amethyst's [`EventCache.kt`](https://github.com/vitorpamplona/amethyst/blob/main/commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/model/cache/EventCache.kt)
   (`LocalCache` is `object LocalCache : EventCache()`). Without a branch the event hits the
   `else` and is dropped with only a `Log.w("Event Not Supported")` — including the
   account's own freshly signed copy. Add it next to a sibling of the same shape.

Then, if relevant: make it `SearchableEvent` (see `event-class-anatomy.md` › Searchable or
not), add it to the subscription filter that should fetch it, and add a test in
`quartz/src/commonTest/...`. Regenerate `nip-catalog.md` with `scripts/nip-catalog.py`.

Each module's `create` is one `when`; keep every module's methods under HotSpot's 8,000-byte JIT
limit (`EventFactoryJitSizeTest` checks them at 6,000).
