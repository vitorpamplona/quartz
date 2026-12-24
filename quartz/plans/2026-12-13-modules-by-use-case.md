# Modules by use case

Status: implemented, awaiting review (2026-12-13; the store split and main's 2.37–2.38 merged 2026-12-23), on
`claude/ecstatic-johnson-dmufuh`. Follows
[2026-12-13-core-is-the-machinery.md](2026-12-13-core-is-the-machinery.md) and
[2026-12-12-engines-out-of-nips.md](2026-12-12-engines-out-of-nips.md).

## Problem

The module split followed how Quartz is built, not what a user wants to do. Three modules happen
to match what people build: `client` (talk to relays), `store` (keep events), `server` (run a
relay). The rest are grouped the way the code was organised:

- `services` is "client and server code that fit nowhere else": NIP-43 and NIP-86 relay servers
  beside a NIP-66 relay prober and a NIP-85 trust index.
- `experimental` and `community` group kinds by maturity and by who wrote the spec. Nobody wants
  "the experimental kinds".
- `cashu` is NIP-60/61/87's kinds, the kind any feed may show, mixed with a Cashu mint client.
- What a user needs to sign or pay is spread out. Signing is in `client` (the NIP-46 bunker and
  remote signer), `androidsigner` (NIP-55) and `nips` (NIP-49, NIP-06, NIP-5F). Paying is in
  `nips` (NIP-47 wallet connect) and `cashu`.

None of these modules has been released (2.36.0 is still the single artifact), so this is the
cheap moment to fix the layout.

## Two kinds of module

**The catalogue is not split by use case.** A user picks features they run; nobody picks the
kinds they will meet, because a feed reaches every kind through reposts, quotes, zaps and
notifications. The import graph says the same. Here are `nips`' 89 packages, sorted into eight
use-case groups, with the imports counted between groups:

| Group | Lines | Imports from other groups |
| ----- | ----- | ------------------------- |
| social (notes, reactions, reposts, lists, long-form, …) | 26k | payments (notes carry zap splits), media |
| messaging (NIP-17, 28, 29, Marmot, …) | 11k | social 26× (DMs import reactions, reposts, lists) |
| payments (NWC, zaps, Bolt12, classifieds, …) | 21k | social 12×, media, messaging |
| media (picture, video, Blossom, live, …) | 11k | social 43× |
| apps (DVMs, git, handlers, napplets, …) | 33k | social 37× |
| identity (NIP-05, 06, 13, 49, …) | 15k | payments, social |
| relay ops (NIP-43, 66, 86) | 6k | none |

Every group but one imports from the others, and several import each other both ways. Per-use-case
kind modules would mean every app adds four or five modules, every loop has to be broken first,
and any public member that names another package's type can't move without breaking compiled
dependents (the same reason kind 0 stayed in core). So `nips` stays the one catalogue, and it
takes the kinds that `experimental`, `community` and `cashu` held.

**Use-case modules hold what a user runs.** Each one is named for the job ("run a relay", "sign",
"pay"), holds that job's engines, and depends on the catalogue only when its job reads kinds from
it.

## The layout

| I want to… | Add | Holds | Depends on |
| ---------- | --- | ----- | ---------- |
| build a Nostr app | `quartz` | everything (the umbrella) | every module |
| connect a bot, CLI or library to relays | `quartz-client` | `NostrClient`, the relay pool, accessories | core, store |
| store events | `quartz-store-sqlite` or `quartz-store-fs` (both 2026-12-23) | the SQLite store (every target but the web), the file system store (JVM) | core, store |
| write an event store | `quartz-store` | the `IEventStore` contract, its conformance suite, NIP-77 sync | core |
| run a relay | `quartz-relay` (was `server`) | the relay engine, NIP-43 membership, NIP-86 management | core, store |
| sign, or be a signer | `quartz-signer` (new) | NIP-46 bunker and remote signer, NIP-55 Android signer, NIP-5F socket signer, NIP-49 encrypted keys, NIP-06 seed words | core, client |
| pay and get paid | `quartz-wallet` (new) | NIP-47 wallet connect (client, service, URI), the Cashu mint client (mint API, blind signatures, P2PK, deterministic secrets) | core, nips, signer |
| know which relays answer | `quartz-monitor` (new) | NIP-66 probing, reachability, strikes | core, nips, store, client |
| rank people by trust | `quartz-trust` (new) | NIP-85 trust index and sync, GrapeRank | core, nips, store, client |
| use git over Nostr | `quartz-git` | NIP-34's git engine | core, nips, store, client |
| use a protocol | `quartz-concord`, `-buzz`, `-contextvm` | one protocol each | as before (`buzz`: `relay` for `server`) |
| use OkHttp, or Namecoin names | `quartz-okhttp`, `quartz-namecoin` | transports | core, nips |
| (pulled in by the above) | `quartz-core`, `quartz-nips` | the machinery; the catalogue of every kind | — ; core |

Removed: `server` (renamed `relay`), `services`, `androidsigner` (into `signer`), `cashu` (kinds
into `nips`, mint client into `wallet`), `experimental` and `community` (into `nips`; GrapeRank's
crawler into `trust`).

### Where each piece goes

| From | Piece | To | Why there |
| ---- | ----- | -- | --------- |
| `server` | everything | `relay` | the name of the job |
| `services` | `nip43RelayMembers/server/`, `nip86RelayManagement/server/` | `relay` | the relay operator's job |
| `nips` | NIP-43's kinds, NIP-86's RPC codecs | `core` | the relay engine now uses them, so core's rule places them there, and the fixtures (which depend on `relay`) still install no catalogue |
| `services` | `nip66RelayMonitor/reachability/` | `monitor` | reads NIP-66's kinds from `nips`, so it can't go into `client` |
| `services` | `nip85TrustedAssertions/users/index/` | `trust` | the same, for NIP-85 |
| `experimental` | `graperank/` engines (crawler, updater, publisher, graph) | `trust` | the second trust algorithm |
| `client` | `nip46RemoteSigner/signer/`, `nip46RemoteSigner/server/` | `signer` | the NIP-46 messages stay in core with `NostrSigner` |
| `androidsigner` | `nip55AndroidSigner/` | `signer` (androidMain) | the androidx dependency is in signer's `androidMain` only |
| `nips` | `nip5fSocketSigner/`, `nip49PrivKeyEnc/`, `nip06KeyDerivation/` | `signer` | nothing in the catalogue uses them but the Cashu seed, which goes to `wallet` |
| `nips` | `nip47WalletConnect/` `Nip47Client`, `Nip47Server`, `Nip47WalletConnect`, `Nip47DeepLink`, `cache/` | `wallet` | NWC's kinds and RPC codecs stay in the catalogue |
| `cashu` | `nip60Cashu/mintApi/`, `bdhke/`, `p2pk/`, `seed/` | `wallet` | the mint client; `DleqProofDto` stays with the token codec that names it |
| `cashu` | NIP-60/61/87 kinds, token codecs | `nips` | kinds a feed shows (nutzaps), in the catalogue |
| `experimental`, `community` | every kind | `nips` | `ExperimentalKindModule` and `CommunityKindModule` keep their names, in `nips` |

FQNs don't change; only the artifact a class ships in does, so the ABI union
(`tools/modules/abi-union-check.py`) must show no removed or changed line.

## Not done

- The zap verifiers (`nip57Zaps/validate/`, `nipB1Bolt12Zaps/verify/`, `nipBCOnchainZaps/verify/`)
  stay in `nips`: the zap builders in the catalogue use them, and a feed checks a zap it shows.
  (NIP-BC's verifier went to `wallet` with the rest of its engines on 2026-12-24: no catalogue
  code called it. See [2026-12-24-quartz-3.0.0.md](2026-12-24-quartz-3.0.0.md) › More modules.)
- The catalogue isn't split. If one use case ever needs a catalogue without most of `nips`
  (a web bundle, say), measure first: the table above says the cut would be social as a base,
  and everything else depending on it.

## Result

| Module | Main lines | Test files | | Module | Main lines | Test files |
| ------ | ---------- | ---------- |-| ------ | ---------- | ---------- |
| nips | 164,337 | 552 | | relay | 8,982 | 53 |
| core | 53,659 | 186 | | trust | 5,790 | 6 |
| client | 24,172 | 157 | | git | 5,516 | 19 |
| buzz | 18,786 | 135 | | contextvm | 4,977 | 15 |
| concord | 17,551 | 65 | | wallet | 4,288 | 22 |
| store | 11,081 | 66 | | namecoin | 2,810 | 5 |
| signer | 11,054 | 36 | | monitor | 1,802 | 6 |
| | | | | okhttp | 498 | 2 |

Fifteen modules instead of seventeen. Core grows by NIP-43's kinds and NIP-86's codecs (51,957 to
53,659 lines); `nips` takes the kinds of `experimental`, `community` and `cashu` (122,786 to
164,337). `test_homes.py` now prefers an infrastructure module (client, relay, store, nips) over a
protocol module that covers a test only by accident (it had sent 29 client tests to `buzz` once
`services` stopped tying with it), and sends a fixture only one module's tests use back to that
module (`BaseDBTest` is `store`'s again).

Checked: the pre-push gate (spotless, `verifyKmpPurity`, the metadata and Android compiles,
`checkKotlinAbi`, `jvmTest`: 8,303 tests, 0 failures); `testAndroidHostTest` for relay (300),
store (226) and signer (126), 0 failures; every module's JS test compile; `check.py` (0
violations, 1,367 test files); `abi-union-check.py HEAD`: 6,394 JVM classes, 6,479 Android
classes and 47,112 klib declarations before and after, 0 missing or changed.

## The store split (2026-12-23)

`quartz-store` held the contract and both stores, so every `quartz-client` user shipped
SQLite's bundled driver: 3.7 MB of native libraries on the JVM (four desktop platforms) and
2.5 MB on Android. The client uses only the store's interfaces. The store is now three modules,
each a job:

- `store` (3,380 lines, 7 test files): `IEventStore`, the conformance suite,
  `ObservableEventStore`, the caches, NIP-77 sync, and the tag indexing both stores share
  (`IndexingStrategy`, `TagNameValueHasher`). Those two stay in the `nip01Core.store.sqlite`
  package, so their FQNs and binaries don't change, and they move from `nonWebMain` to
  `commonMain`.
- `store-sqlite` (5,508 lines, 46 test files): `EventStore`, `SQLiteEventStore` and the bundled
  driver, in `nonWebMain`.
- `store-fs` (2,406 lines, 13 test files): `FsEventStore`, in `jvmMain`.

The relay was the only main code that named the SQLite store, in an `is EventStore` check. Three
of its decisions depend on it: whether a write keeps NEG-OPEN snapshots it can't touch, whether a
search filter does too, and whether every caller shares one snapshot. The check is now a public
marker in `store`, `FilterLocalEventStore`, which `EventStore` implements (a minor: `EventStore`
gains a supertype, and the JVM dump gains the interface and its `DefaultImpls`). A wrapper still
doesn't inherit it, so the relay behaves as before. A third-party store that keeps the same
promises can now implement it too.

Tests that store events through SQLite take `store-sqlite` as a test dependency (`TEST_DEPS`:
client, git, monitor, nips, relay, signer, trust), and so does the fixtures module, whose
`TestRelay` serves from it. Three tests of `store`'s own code that run against SQLite
(`NdjsonImportExportTest`, `EventStoreProjectionTest`, `StoreWrapperForwardingTest`), and the
SQLite conformance run, live in `store-sqlite`: `store`'s tests can't depend on a module that
depends on `store`. The Android namespace turns a hyphen into a dot
(`com.vitorpamplona.quartz.store.sqlite`).

JVM runtime classpath: `quartz-client` 18.2 MB, with no SQLite driver; `quartz-store-sqlite`
20.6 MB against `quartz-store-fs`'s 16.8 MB.

## Merging main's 2.37–2.38 (2026-12-23)

Main kept adding to the one-module tree while this branch split it; the merge placed main's new
files by `modules.py`'s rules and `test_homes.py`, and four of them showed where a rule had to
move:

- BIP-352's `SilentPayments` and `SilentPaymentAddress` go to `core`, beside PSBT and Taproot:
  `NostrSigner` gained `silentPaymentEcdhShare`, so the scan key's ECDH stays in the signer.
  `SilentPaymentBuilder` and the address codecs stay in `nips`. The BIP-352 vectors, read by
  tests in both, are a `testing` fixture.
- Buzz's NIP-MA `MembershipAuthority` goes to `nips`: NIP-29's `GroupMetadataEvent` and
  `GroupMembersEvent` read its tags, as with `BuzzChannelLabels`.
- Main's five new kinds (Buzz's Scheduled Send and its status, Relay Admin Set Grant, Agent Role
  Grant; Concord's Seal Page) are registered in their `KindModule`s, since there is no
  `EventFactory` `when` left to add them to; the registry golden lists them.
- The regtest check (`tools/bitcoind-regtest/run.sh`, CI's `Regtest Report`) runs and reports
  `:quartz:nips:jvmTest`, and the `-PbitcoindRpc` forwarder is in the convention plugin.

A module boundary also stops two things that compiled in one module: a smart cast on another
module's public property (one Concord test needed `!!`) and a test calling another module's
`internal` helper (`SilentPayments.inputPrivateKey`, `sumPrivateKeys`, now `@InternalQuartzApi`).

## Steps

1. Rename `server` to `relay` (directory, Gradle path, artifact, fixtures, docs, CI).
2. `signer`, `wallet`, `monitor`, `trust`: new modules; move the files; tests follow
   (`test_homes.py`).
3. Dissolve `services`, `androidsigner`, `cashu`, `experimental`, `community`; the kind modules
   move into `nips`.
4. `modules.py`, `check.py`, the umbrella and its XCFramework, the web kind loaders, ABI dumps.
5. README's "I want to…" table, AGENTS.md, CLIENT.md, RELAY.md, the agent skill.
6. Full JVM suite, Android host tests for relay and store, the JS compiles, the ABI union.
