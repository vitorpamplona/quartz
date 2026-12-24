# Core is the machinery

Status: implemented, awaiting review (2026-12-13), on `claude/ecstatic-johnson-dmufuh`. Follows
[2026-12-12-modular-artifacts.md](2026-12-12-modular-artifacts.md).

## Problem

`quartz-core` was cut as "the protocol's own kinds": events, signers and the relay wire, but also
whatever NIP sat next to them when the split happened: NIP-02 follow lists, NIP-13 proof of
work, NIP-49 encrypted keys, and whole tag packages of which kind 0 uses a part. Nothing in
core's machinery used them, so an app that wants only the protocol (a relay, a DVM, a signer, a
bot) carried them anyway, and there was no rule to say what the next NIP in core should be.

## The rule

A NIP is in core if the machinery uses it (the signers, the relay protocol, or `store`, `client`
and `server`, which depend on core alone), or if it is one of the two kinds every app reads to
reach anyone: kind 0 profiles and NIP-65 relay lists. Everything else, the app kinds, is in
`nips`. Being common in clients isn't enough: kind 1 notes, reactions, reposts, follow lists and
lists are in almost every client and are `nips`'. Neither does being a hub inside the catalogue: NIP-73's external ids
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

| Kind 0 and what its public members name | Why it stays |
| ---------------------------------------- | ------------ |
| `nip01Core/metadata/` | every app reads profiles |
| NIP-39 identities, NIP-31 alt | `MetadataEvent`'s claims and its builders |
| NIP-68 `PictureMeta`, NIP-92 `IMetaTag`, NIP-94's file tags, NIP-36 `ContentWarningTag` | the profile's picture and banner meta |

Kind 0's members name those types, and turning a member into an extension breaks code compiled
against 2.36, so they stay with it: 53 files, found by following references from
`nip01Core/metadata/`. Only those files: the rest of NIP-36, 68, 92 and 94 is `nips`'.

| Moves to `nips` | Files | Lines |
| --------------- | ----: | ----: |
| NIP-02 follow lists | 6 | 696 |
| NIP-13 proof of work | 10 | 1,014 |
| NIP-49 encrypted private keys | 4 | 643 |
| NIP-36, NIP-68, NIP-92 and NIP-94 files kind 0 doesn't name | 7 | 223 |

Core goes from 54,538 to 51,957 lines; `nips` from 120,203 to 122,786. Core's only tie to kind 3
was `Kind.isReplaceable()`, which named `ContactListEvent` for its number; it now names the
numbers.

A first pass moved kind 0 out too, as an app kind like kind 1; it came back, with its 53 files,
because every app reads it.

## Compatibility

Packages and class names don't change, and the umbrella depends on every module, so nobody
building against `quartz` sees a difference. `quartz-core` and the kind registry aren't on `main`
yet, so moving kind 3 from `CoreKindModule` to `NipsKindModule` breaks no released API. The union
of the ABI dumps (`tools/modules/abi-union-check.py`) is unchanged.

## NIP-70

NIP-70 says a relay must reject an event carrying the `["-"]` tag unless the client authenticated
(NIP-42) as the event's author. `quartz-server` checked nothing: anyone could republish someone's
protected event to a Quartz relay (`NostrServerProtectedEventsTest` reproduced it: `OK true` with
no AUTH, and with AUTH as someone else). `RelaySession` now rejects it, before the policy stack,
with `OK false` and `auth-required: this event may only be published by its author`, the
spec's own example, whether the connection authenticated as no one or as someone else; it can
then AUTH as the author. The NIP-FE HTTP transport goes through the same session, so it is
covered too.

NIP-70 also says "Reposts of protected events MUST NOT embed the reposted event. If a repost of
a protected event embeds the event anyway, relays SHOULD summarily reject it." The reposts are
NIP-18's kinds 6 and 16, whose content is the reposted event's JSON or empty. Their classes are
`nips`', which the relay doesn't depend on, so `ProtectedReposts` knows them by number (a relay
test pins the numbers to `RepostEvent.KIND` and `GenericRepostEvent.KIND`) and reads the content
with core's lenient rumor parser: a copy with its id or signature stripped still counts, and
content that is empty or not a JSON object embeds nothing. `RelaySession` rejects one, after the
author check and before the policy stack, with `OK false` and `invalid: a repost must not embed a
protected event`, whoever publishes it, the author included: "summarily", and authenticating
can't make it valid, so not `auth-required:`. It is on with no switch, like the MUST beside it:
the spec forbids the embedding to clients, so no well-behaved one is refused, and the kind
registry wasn't asked because what it knows depends on the modules a relay installed. The client
side of the same rule: `RepostEvent.build` and `GenericRepostEvent.build` leave a protected
event's JSON out of the content, keeping the `e`, `p` and `k` tags that point at it.

Not done: `NostrServer.ingest()`, the trusted path for mirrors and imports, checks neither rule;
its callers own their screening.

Left out on purpose (decided 2026-12-24): NIP-72's post approvals (kind 4550) also carry the
approved event's JSON, which `CommunityPostApprovalEvent.build` always embeds, but NIP-70 names
only reposts, so neither the relay nor the builder treats approvals differently. Revisit if
NIP-70 grows to cover them.

## Steps

1. Move the packages and their tests (`test_homes.py` decides each test's module); the core tests
   that touched them split, the touching case going to `nips`.
2. Move kind 3's registration from `CoreKindModule` to `NipsKindModule`.
3. `modules.py`'s `CORE_PKGS` and file rules list what stays; `check.py` keeps it there.
4. NIP-70 in the server, test first.
5. AGENTS.md, the README, `RELAY.md` and the distributed skill describe core by the rule.
