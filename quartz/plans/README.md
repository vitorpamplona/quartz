# quartz plans

_Indexed 2026-12-13: 44 plans, 29 open (queued, in progress, drafts and decisions), 15 archived. A plan whose status says shipped or done goes to `archive/`; add a row here when you add a plan, and move its row when you archive it._

## Queued
| Plan | Summary |
| ---- | ------- |
| [2026-11-23-gc-pressure-audit.md](2026-11-23-gc-pressure-audit.md) | Allocation (not CPU) audit with `GcPressureBenchmark`: the parser and verify are lean (parse allocates what the Event keeps; verify 15 B), and the garbage comes after: hint providers ~600 B/event, kind-0 search 2.3 KB/profile/term, `ContactTag.parseValid` 532 B/p-tag (regex), SQLite ~1.6 KB/insert, 164 KB per 500-author REQ (writer buffer regrowth), a continuation per frame once listeners exist, an `EventInterner` that never drops dead entries. 25 ranked items, nearly all compatible. |
| [2026-11-06-performance-review.md](2026-11-06-performance-review.md) | Library-wide perf review: verify is ~95% of ingest CPU (parse ~1 µs/event, verify ~37 µs). Shipped an 18x custom-emoji split (and its rendering bug), copy-free native id hashing, index-pulling parallel verify (unweighted `verifySchnorrBatch` left open); ranked backlog led by a covering `event_tags` index and multi-filter merge routing. |
| [2026-05-08-local-headers-explorer.md](2026-05-08-local-headers-explorer.md) | Headers-only Bitcoin P2P client to verify NIP-03 OTS attestations without a trusted block explorer. |
| [2026-06-12-giftwrap-deletion-requests.md](2026-06-12-giftwrap-deletion-requests.md) | Let a recipient-authored kind-5 delete/block a gift wrap (kind 1059) addressed to them. |
| [2026-07-03-incremental-negentropy-storage.md](2026-07-03-incremental-negentropy-storage.md) | Always-current (created_at, id) index so cold NEG-OPENs stop paying a full scan + seal (~340 ms at 50k vs strfry's ~21 ms). |
| [2026-07-04-small-req-floor.md](2026-07-04-small-req-floor.md) | Small-REQ dispatch floor: decomposed, inline fast path tried and reverted (no wire-level win); floor is transport-side. |
| [2026-08-13-gpu-pow-mining.md](2026-08-13-gpu-pow-mining.md) | GPU NIP-13 mining declined (ARMv8 has SHA-256 in silicon, mobile GPUs do not). Midstate is ~3x on JVM targets; Android hinges on Conscrypt per-digest JNI cost, still unmeasured. created_at refresh while mining shipped. |
| [2026-09-22-cyberspace-region-bags.md](2026-09-22-cyberspace-region-bags.md) | Open `kind 33330` region bags: §2 coordinates, §4 Cantor roots, §7.2 region keys, §7.7 hint sweeps, §7.6 item verification. Reverses SNO's D2 — §7.7 says a seeker's position never enters the cost, and a key is 1.2 ms at h8 against the spec's own 1.3 ms. Three layers: quartz, `amy`, and a tap-to-search card. |
| [2026-10-20-quartz-crypto-module.md](2026-10-20-quartz-crypto-module.md) | Superseded: carried out as the separate vitorpamplona/crypto-kmp repo (`com.vitorpamplona.crypto.*`), which quartz takes as `api(libs.crypto)` and quic-kmp 2.0 uses instead of quartz. Phase 2 (a hot-path API for quic) and quic on native remain open there. |

## Designs, reviews and investigations
| Plan | Summary |
| ---- | ------- |
| [2026-12-13-core-is-the-machinery.md](2026-12-13-core-is-the-machinery.md) | Implemented, awaiting review: a NIP is in `quartz-core` if the signers, the relay protocol or store, client and server use it, plus kind 0 and NIP-65, which every app reads. NIP-02, 13, 49 and the tag files kind 0 doesn't name move to `quartz-nips` (core 54.5k to 52.0k lines); NIP-73 stays in `nips`. `quartz-server` now enforces NIP-70: a protected event needs AUTH as its author. |
| [2026-12-13-tests-into-modules.md](2026-12-13-tests-into-modules.md) | Implemented, awaiting review: every test moves from the umbrella into the module it tests (`tools/modules/test_homes.py` decides: the subject's module, with test dependencies that make no cycle; core's tests stay alone), shared fixtures into an unpublished `quartz/testing` module, and only the all-kinds sweeps, goldens and doc samples stay in the umbrella. `check.py` enforces test placement. A one-line change in buzz reruns 1,315 tests in 23 s instead of 8,295 in 389 s. |
| [2026-12-12-engines-out-of-nips.md](2026-12-12-engines-out-of-nips.md) | Implemented, awaiting review: `quartz-nips` becomes the catalogue alone. NIP-34's git engine goes to `quartz-git`, NIP-05's Namecoin transports and iOS cinterops to `quartz-namecoin`, NIP-55 to `quartz-androidsigner`, the OkHttp adapters to `quartz-okhttp`; `nips` keeps no OkHttp or Android dependency. NIP-47 and NIP-06 leave `core` through a `KindModule.jsonCodecs` hook. The OpenTimestamps verifier and the URL detector stay, since public signatures name them. No FQN or signature changes. |
| [2026-12-12-modular-artifacts.md](2026-12-12-modular-artifacts.md) | Implemented, awaiting review: split the one artifact into `quartz-core` (model, signers, wire, kind registry), `quartz-nips`, `-store`, `-client`, `-server`, `-services` and protocol-family modules, with `quartz` as the umbrella so nothing breaks. One `KindRegistry` (ServiceLoader / `@EagerInitialization` discovery) replaces `EventFactory`'s 2,891-line `when` and the hand-kept `KindNames`, `ContentFormats`, `SearchableKinds`. Before/after measurements: incremental builds 2–4× faster, a client consumer ships 24% of the jar, a no-change build 2 s slower. |
| [2026-12-03-nip5f-socket-signer.md](2026-12-03-nip5f-socket-signer.md) | NIP-5F (Unix socket signer): Quartz's client, signer and JVM socket; how several signers share one computer (lock file, connect probe, stale-socket cleanup, `NOSTR_SIGNER_SOCKET`); Amethyst's login and signer. |
| [2026-11-18-concord-roles-v2-resync.md](2026-11-18-concord-roles-v2-resync.md) | Upstream review of Concord and Armada against Quartz and Amethyst: roles v2, per-PR status of the upstream branches, what to resync. |
| [2026-11-11-observer-site.md](2026-11-11-observer-site.md) | Agreed design: a person's front pages published as one public nsite (NIP-5A). |
| [2026-11-11-paper-boundary-v2.md](2026-11-11-paper-boundary-v2.md) | Agreed and implemented in Brainstorm: the hardened front-page validator both apps implement. |
| [2026-11-10-agent-credentials-nip.md](2026-11-10-agent-credentials-nip.md) | Draft NIP (now NIP-FA) for the user's preferred AI agent and its credentials. |
| [2026-10-30-jester-chess-gaps.md](2026-10-30-jester-chess-gaps.md) | Jester chess: what the protocol leaves out and how to fill it. Partly implemented in Quartz (2026-10-31). |
| [2026-10-29-local-relays-are-the-apps-call.md](2026-10-29-local-relays-are-the-apps-call.md) | Decision: whether to dial a localhost/LAN relay is the app's call (a predicate), not the parser's. Precedent cited by AGENTS.md › Rules. |
| [2026-09-29-graph-link-vocabulary.md](2026-09-29-graph-link-vocabulary.md) | Draft for review: what each kind's references mean, as graph relations. Its per-class table lives in the nostr-expert skill (`references/graph-link-appendix.md`). |
| [2026-09-29-concord-spec-conformance.md](2026-09-29-concord-spec-conformance.md) | Concord conformance review against spec `b84554e`: each CORD marked fixed or open. |
| [2026-08-03-poolrequests-lock-contention.md](2026-08-03-poolrequests-lock-contention.md) | Analysis: a suspending `Mutex` for PoolRequests' subscription state would cost more than it saves; recommendation is not to use it. |
| [2026-07-17-nip46-remote-signer-self-pubkey.md](2026-07-17-nip46-remote-signer-self-pubkey.md) | Design, not started: a NIP-46 remote signer's `pubKey` must be the user identity, not the transport key. |
| [2026-07-16-relay-limits.md](2026-07-16-relay-limits.md) | Relay `LIMITS` frame (nips#1434): what is done and the roadmap. |
| [2026-07-11-concord-event-classes.md](2026-07-11-concord-event-classes.md) | Move the Concord layer from `ConcordKinds` constants and raw tags to per-kind event classes in the nip88Polls layout. |
| [2026-07-10-graperank-connect-storm.md](2026-07-10-graperank-connect-storm.md) | GrapeRank crawl spends its time connecting: keep sockets between drains, connect once, wait once. |
| [2026-07-04-negentropy-reconcile-profiling.md](2026-07-04-negentropy-reconcile-profiling.md) | Where geode's NIP-77 sync time goes; the fix core later shipped through kmp-negentropy v1.1.1. |
| [2026-07-02-nostrclient-receiver-perf.md](2026-07-02-nostrclient-receiver-perf.md) | NostrClient receiver review and production measurements, with a harness; adaptive concurrency proposed. |

## Archived (shipped)
| Plan | Summary |
| ---- | ------- |
| [archive/2026-08-04-yggdrasil-ipv6-relays.md](archive/2026-08-04-yggdrasil-ipv6-relays.md) | Relays over Yggdrasil (IPv6 overlay): the four gaps found are closed. |
| [archive/2026-07-27-negentropy-notice-rejection-stall.md](archive/2026-07-27-negentropy-notice-rejection-stall.md) | NIP-77 client stalled against relays that refuse negentropy via NOTICE: root-caused, fixed, regression-tested. |
| [archive/2026-07-23-bolt12-zap-interop-vectors.md](archive/2026-07-23-bolt12-zap-interop-vectors.md) | BOLT12 zap proof verification interop vectors: both work items shipped, one upstream caveat. |
| [archive/2026-07-21-sqlite-query-scaling.md](archive/2026-07-21-sqlite-query-scaling.md) | SQLite query scaling: contentless FTS with rowid search, tag-path merge, pooled statements. |
| [archive/2026-07-04-sync-serialization-and-ingest-latency.md](archive/2026-07-04-sync-serialization-and-ingest-latency.md) | NEG-MSG serialization fixed (~2.5-2.8x); ingest latency measured and not worth changing. |
| [archive/2026-07-04-profiles-query-plan.md](archive/2026-07-04-profiles-query-plan.md) | Why the kind-0 + authors `profiles` query scanned, and the order-preserving fix that shipped. |
| [archive/2026-07-04-follow-feed-read-tradeoff.md](archive/2026-07-04-follow-feed-read-tradeoff.md) | Follow-feed read/write/size tradeoff measured at 1M events; the k-way merge shipped. |
| [archive/2026-11-05-git-fetch-costs.md](archive/2026-11-05-git-fetch-costs.md) | NIP-34 history/blame fetch commits plus only the path's trees (11.5 MB to 3.6-4.3 MB; app blame under 6 s, was 30-60 s); content search streams packs and skips binary and oversized files. |
| [archive/2026-06-03-fix-nip46-bunker-double-resume-plan.md](archive/2026-06-03-fix-nip46-bunker-double-resume-plan.md) | Fix NIP-46 bunker double-resume crash and retry id-reuse races via Channel-per-request + fresh id per attempt. |
| [archive/2026-06-04-auth-scope-vs-policy.md](archive/2026-06-04-auth-scope-vs-policy.md) | Move relay-server authenticated-identity state from the policy into the engine-owned connection scope. |
| [archive/2026-06-09-clink.md](archive/2026-06-09-clink.md) | Implement CLINK (Offers/Debits/Manage) Lightning-over-Nostr pointers, events, and client/server in Quartz. |
| [archive/2026-06-11-runstr-interop.md](archive/2026-06-11-runstr-interop.md) | RUNSTR kind-1301 workout events and supporting fitness kinds in Quartz plus Amethyst fitness screens. |
| [archive/2026-06-19-napplet-nip5a-resolver.md](archive/2026-06-19-napplet-nip5a-resolver.md) | Platform-agnostic NIP-5A static-site resolver verifying content-addressed Blossom blobs against signed manifests. |
| [archive/2026-06-20-powr-interop.md](archive/2026-06-20-powr-interop.md) | Parse and render the POWR/NIP-101e kind-1301 strength-workout dialect alongside the existing RUNSTR dialect. |
| [archive/2026-06-28-git-smart-http-browser.md](archive/2026-06-28-git-smart-http-browser.md) | Git smart-HTTP v2 client to browse NIP-34 repo file trees and render source from the clone URL. |
