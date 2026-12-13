# Core is the machinery

Status: implemented, awaiting review (2026-12-13), on `claude/ecstatic-johnson-dmufuh`. Follows
[2026-12-12-modular-artifacts.md](2026-12-12-modular-artifacts.md).

## Problem

`quartz-core` was cut as "the protocol's own kinds": events, signers and the relay wire, but also
whatever NIP sat next to them when the split happened: kind 0 profiles, NIP-02 follow lists,
NIP-13 proof of work, NIP-49 encrypted keys, NIP-39 identities and the picture, imeta and
file-metadata tags kind 0 reads. Nothing in core's machinery used them, so an app that wants
only the protocol (a relay, a DVM, a signer, a bot) carried them anyway, and there was no rule to
say what the next NIP in core should be.

## The rule

A NIP is in core only if the machinery uses it: the signers, the relay protocol, or `store`,
`client` and `server`, which depend on core alone. Everything else, the app kinds, is in `nips`.
Being popular doesn't make a kind core: kind 1 notes, reactions, reposts and lists are in almost
every client and are `nips`'. Neither does being a hub inside the catalogue: NIP-73's external ids
are what NIP-22 comments, NIP-25 reactions, highlights and voice messages share, and nothing in
the machinery reads them, so they are `nips`'.

The evidence is the symbol index (`tools/modules/symidx.py`): for each package in core, which core
packages and which of `store`, `client` and `server` reference it.

| Stays in core | Because |
| ------------- | ------- |
| NIP-01 (events, tags, filters, relay messages, Kite, hints) | the protocol itself |
| NIP-19, NIP-21 | keys and references the signers, hints and gift wraps parse |
| NIP-04, NIP-44, NIP-59 | `NostrSigner`'s encrypt and decrypt, and the gift wraps they open |
| NIP-46 | a signer |
| NIP-09, NIP-40, NIP-62 | what the store and the relay apply: deletions, expiry, vanish |
| NIP-11, NIP-42, NIP-45, NIP-50, NIP-65, NIP-77, NIP-98, NIP-FE | relay info, auth, count, search, outbox, sync, HTTP auth, relay over HTTP: client and server |
| NIP-70 | the relay must enforce it, and now does (below) |
| NIP-57's zap kinds, NIP-BC's psbt and taproot, `lightning/` | `NostrSigner`'s public signatures name them, until 3.0 |

| Moves to `nips` | Lines |
| --------------- | ----: |
| kind 0, `nip01Core/metadata/` | 1,515 |
| NIP-02 follow lists | 696 |
| NIP-13 proof of work | 1,014 |
| NIP-39 external identities | 470 |
| NIP-49 encrypted private keys | 643 |
| the tags only kind 0 reads: NIP-68 picture meta, NIP-92 imeta, NIP-94 file metadata, NIP-31 alt, NIP-36 content warning | 1,465 |

Core goes from 54,538 to 48,686 lines; `nips` from 120,203 to 126,044.

Kind 0 is the one judgement call: NIP-01 defines it, but it is an app kind like kind 1, and a
relay, a DVM or a signer never reads it. Core's only tie to kinds 0 and 3 was
`Kind.isReplaceable()`, which named their classes for their numbers; it now names the numbers.

## Compatibility

Packages and class names don't change, and the umbrella depends on every module, so nobody
building against `quartz` sees a difference. `quartz-core` and the kind registry aren't on `main`
yet, so moving kinds from `CoreKindModule` to `NipsKindModule` breaks no released API. The union
of the ABI dumps (`tools/modules/abi-union-check.py`) is unchanged but for one line:
`CoreKindModule.indexableFields`, an override that held only kind 0 and now inherits the
interface's default.

## NIP-70

NIP-70 says a relay must reject an event carrying the `["-"]` tag unless the client authenticated
(NIP-42) as the event's author. `quartz-server` checked nothing: anyone could republish someone's
protected event to a Quartz relay (`NostrServerProtectedEventsTest` reproduced it: `OK true` with
no AUTH, and with AUTH as someone else). `RelaySession` now rejects it, before the policy stack,
with `OK false` and `auth-required: this event may only be published by its author`, the
spec's own example, whether the connection authenticated as no one or as someone else; it can
then AUTH as the author. The NIP-FE HTTP transport goes through the same session, so it is
covered too.

Not done: NIP-70's SHOULD that a relay reject a repost embedding a protected event (the repost
kinds are `nips`', which the server doesn't depend on), and `NostrServer.ingest()`, the trusted
path for mirrors and imports, whose callers own their screening.

## Steps

1. Move the packages and their tests (`test_homes.py` decides each test's module); the three
   core tests that touched them split, the touching case going to `nips`.
2. Move their registrations from `CoreKindModule` to `NipsKindModule`.
3. `modules.py`'s `CORE_PKGS` lists the rule's packages; `check.py` keeps them there.
4. NIP-70 in the server, test first.
5. AGENTS.md, the README, `RELAY.md` and the distributed skill describe core by the rule.
