---
name: nostr-expert
description: Quartz Nostr code: adding or fixing an event class (tags/ codecs, TagArrayExt, builders, hint providers, SearchableEvent), EventFactory and KindModule registration, NIP-19 bech32, NIP-44, hex/time/hash utils, NIP-05 resolution, NIP specs. Use before writing protocol code in quartz/.
---

# Nostr in Quartz

Quartz (`quartz/<module>/src/commonMain/kotlin/com/vitorpamplona/quartz/`, one Gradle module per
artifact: `core`, `nips`, `client`, …) has one package per
NIP — `nipXX<Name>/` directories (hex ids too: `nip5aStaticWebsites`,
`nipB7Blossom`, `nipXX…` for unnumbered drafts) — plus `experimental/` and the non-NIP
protocol families (`marmot/`, `concord/`, `contextvm/`, `buzz/`, …)
listed at the top of AGENTS.md. `references/nip-catalog.md` maps every package
to its event classes and kinds.

## Look up a NIP

1. The spec is the source of truth: `https://github.com/nostr-protocol/nips/blob/master/NN.md`
   (zero-pad: `01.md`; hex ids as named: `B7.md`).
2. `.claude/skills/nostr-expert/scripts/nip-lookup.sh NN` lists the package's files
   (`NN` decimal or two-char hex; a word does a text search across `nip*` packages).
3. `grep -rln "NIP-NN\|nipNN" quartz/*/src/` for code outside the package.
4. Keep what the NIP requires apart from what Quartz already does and from your advice.

## Building events

**Adding or changing an event class: read `references/event-class-anatomy.md` first.** It is
the layout every class follows (modelled on `nip88Polls/`): tag codecs under `tags/`,
`TagArrayExt.kt` readers, `TagArrayBuilderExt.kt` writers, a companion `build()`, a semantic
method for every `a` / `e` / `p` / `q`, hint providers that read through those methods,
`nostr:` URIs in text, the `SearchableEvent` decision, shared-kind splits, and every
registration with the test that enforces it. `scripts/event-pattern-audit.py <package>` lists
classes that drift from it; fix what it lists in the package you touch.

Every event class has `const val KIND` and a companion `build(...)` returning an unsigned
`EventTemplate<T>`; a `NostrSigner` signs it (`nip01Core/signers/NostrSigner.kt`:
`NostrSignerInternal` holds a local key; NIP-46's `NostrSignerRemote` and NIP-55's
`NostrSignerExternal` implement the same interface).
`references/event-hierarchy.md` covers the base classes.

```kotlin
// nip01Core/signers/EventTemplate.kt
inline fun <T : Event> eventTemplate(kind: Int, description: String, createdAt: Long = TimeUtils.now(),
    initializer: TagArrayBuilder<T>.() -> Unit = {}) = EventTemplate<T>(createdAt, kind, tagArray(initializer), description)

// usage — nip10Notes/TextNoteEvent.kt
val template = TextNoteEvent.build("gm", replyingTo = parentHintBundle) { hashtag("nostr") }
val signed: TextNoteEvent = signer.sign(template)
```

- Edit an existing event's tags with `eventUpdate(base) { … }` / `event.update { … }`.
- Tags: each tag is a `XxxTag` codec + `TagArrayBuilderExt.kt` writer + `TagArrayExt.kt`
  reader in its NIP package. Grep for the builder before writing `add(arrayOf(...))`.
  See `references/tag-patterns.md`.
- Kind ranges (`nip01Core/core/Kind.kt`): `isRegular()` is `> 0 && < 10_000 && != 3`
  (kind 0 and 3 are replaceable), `isReplaceable()` is 0, 3 and 10000–19999,
  `isEphemeral()` 20000–29999, `isAddressable()` 30000–39999.
- A new kind needs a class and, in its module's `kinds/<Name>KindModule.kt`, a `kinds` entry, a
  `create` branch and a `names` entry, or it parses as a plain `Event`; then re-record
  `kind-registry.golden`: `references/event-factory.md`, and the registration table in
  `references/event-class-anatomy.md`. Amethyst then needs its own `LocalCache` dispatch
  branch (a separate repo, after the release that ships the kind), or the app drops the event.

## Hex (`nip01Core/core/HexKey.kt`, `utils/Hex.kt`)

Pubkeys, ids and signatures are lower-case hex `HexKey` (`= String`). Never hand-roll a
byte loop or pull in a hex library.

```kotlin
bytes.toHexKey()               // ByteArray -> hex
hex.hexToByteArray()           // throws on bad input
input.hexToByteArrayOrNull()   // null on invalid hex
Hex.isHex(input); Hex.isHex64(input)   // isHex64: fast path for a 32-byte key/id
hex.isValid()                  // 64 chars + valid hex
Hex.isEqual(hex, bytes)        // compare without decoding
```

`PUBKEY_LENGTH` / `EVENT_ID_LENGTH` (both 64) live in `nip01Core.core`.

## Time, randomness, hashing

```kotlin
TimeUtils.now()             // utils/TimeUtils.kt — Unix SECONDS for created_at
TimeUtils.oneHourAgo()      // relative bounds (…Ago / …FromNow), also seconds
RandomInstance.bytes(32)    // com.vitorpamplona.crypto.random (crypto-kmp) — secure random, not kotlin.random
RandomInstance.randomChars()     // 16-char subscription id
sha256(bytes)               // com.vitorpamplona.crypto.sha2.sha256 (crypto-kmp)
EventHasher.hashId(pubKey, createdAt, kind, tags, content)          // nip01Core/crypto/
EventHasher.hashIdCheck(id, pubKey, createdAt, kind, tags, content) // verify untrusted ids
```

Use `EventHasher`, not `sha256` over your own JSON — the NIP-01 serialization is exact.
Verification: `event.verify()` / `checkSignature()` in `nip01Core/crypto/EventExt.kt`.

## Encryption

App code encrypts through the signer — `signer.nip44Encrypt(plaintext, toPublicKey)`,
`signer.nip44Decrypt(ciphertext, fromPublicKey)`, or `signer.decrypt(...)` (picks NIP-04
vs NIP-44) — so remote and external signers work. `Nip44.encrypt/decrypt`
(`nip44Encryption/Nip44.kt`) is for code that holds the raw key. NIP-04 is legacy.
See `references/crypto-and-encryption.md`.

## NIP-19 bech32

```kotlin
pubkeyBytes.toNpub(); privKeyBytes.toNsec(); idBytes.toNote()     // nip19Bech32/ByteArrayExt.kt
NEvent.create(idHex, authorHex, kind, relays); NProfile.create(pubkeyHex, relays)
event.toNIP19(relayHint)                                          // naddr or nevent
when (val e = Nip19Parser.uriToRoute(input)?.entity) { is NPub -> e.hex; is NAddress -> e.aTag(); … }
```

There is no `Nip19.npubEncode` and entities have no `toBech32()`. See
`references/nip19-bech32.md`.

## Resolving user input to a pubkey

**Before writing `if (isHex) … else if (npub) … else if ("@" in s) fetchWellKnown()`,
stop — it exists.**

```kotlin
import com.vitorpamplona.quartz.nip05DnsIdentifiers.resolveUserHexOrNull

// hex | npub1… | nprofile1… | nsec1… | name@domain.tld  ->  HexKey? (null if unrecognized or lookup fails)
val pubkey = resolveUserHexOrNull(userInput, nip05Client)
```

- Tries the synchronous hex/bech32 path first (`decodePublicKeyAsHexOrNull`); only
  NIP-05-shaped input hits the network. `suspend`; re-throws only
  `CancellationException`. Pass `nip05Client = null` offline.
- Client: `Nip05Client(fetcher = OkHttpNip05Fetcher { _ -> okHttp })`
  (`jvmAndroid/.../nip05DnsIdentifiers/OkHttpNip05Fetcher.kt`). The fetcher runs on IO and
  refuses redirects per NIP-05 — don't re-implement `.well-known/nostr.json`.
- Verify a claimed identifier: `nip05Client.verify(Nip05Id.parse(id)!!, pubkey)`.

Full API (`Nip05Id`, `Nip05Parser`, `KeyInfoSet`, Namecoin `.bit`) and the anti-pattern:
`references/nip05-identifiers.md`.

## Relays

Relay operations (fetch, page, publish-and-confirm, count, negentropy) are
`INostrClient` extensions — see AGENTS.md › Rules ("Reuse before writing") and the catalog in
`quartz/client/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/accessories/README.md`.
`quartz/CLIENT.md` walks through a client end to end; `quartz/RELAY.md` covers the relay server.

## References

- `references/event-class-anatomy.md` — how an event class is laid out and registered; the checklist for a new kind
- `references/nip-catalog.md` — every package → event classes and kinds (generated by
  `scripts/nip-catalog.py`; regenerate, don't hand-edit)
- `references/event-hierarchy.md` — `Event` / `BaseReplaceableEvent` / `BaseAddressableEvent`, kind ranges, hint interfaces
- `references/tag-patterns.md` — tag codec layout, `TagArrayBuilder`, core tags, readers
- `references/event-factory.md` — `EventFactory`, `KindRegistry`, the `KindModule`s and the registrations a new kind needs
- `references/nip19-bech32.md` — `Nip19Parser`, entities, encoders
- `references/nip05-identifiers.md` — `resolveUserHexOrNull`, `Nip05Client`, Namecoin
- `references/crypto-and-encryption.md` — `EventHasher`, `Nip01Crypto`, NIP-44
- `references/graph-link-appendix.md` — every event class and what each of its references means
  (one row per class; add yours)
- `references/large-cache.md` — `LargeCache`, Quartz's concurrent map (Amethyst's `LocalCache` sits on it)
- `scripts/nip-lookup.sh` — files of one NIP package, or a text search
- `scripts/event-pattern-audit.py [package]` — event classes that drift from the anatomy

Related: the `event-store-semantics` skill (stores, NIP-50 search); NIP-85 assertions in
`quartz/agent-skill/quartz/references/nip85-trusted-assertions.md`; source sets and
expect/actual in AGENTS.md › Layout.
