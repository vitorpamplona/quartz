# Concord resync: channel lockdown, sealed history, `history` planes (2026-12-13)

Upstream review and catch-up. Compares concord-protocol/concord from the last sync point
(`e28efe0`, 2026-11-09, see [2026-11-18-concord-roles-v2-resync.md](2026-11-18-concord-roles-v2-resync.md))
to `7e4eb23` (2026-11-25, merge of `channel-lockdown`), and Armada `01ac8ac2` (v0.69.19,
2026-12-11) for how the other client reads the new text. "Inferred" marks a claim not confirmed
in source or by a test.

## What changed upstream

Five commits, all in CORD-02, CORD-03, CORD-04 and `examples.md`:

| Commit | Section | Change | Affects us? | What we did |
|---|---|---|---|---|
| `06c8c3e` | CORD-04 §8 | A reaction whose author lacks Add Reactions in its Channel, by the Roster as it stands, is not counted, shown or listed (ignored, never deleted). Armada applies it on Roles v2 only. | Yes: our fold counted every reaction. | `ConcordCommunityState.reactionCounts`; `ConcordChatFold.reactions()` skips them. Amethyst's session holds such a reaction back and re-judges it on every fold. |
| `f44b380` | CORD-03 §1 | **Locked Channels**: a restricted Channel where `@everyone` also lacks Add Reactions and Connect. Writer entry `"locked": true`; every write (reactions, deletions, voice presence 23313 and directives 23314) moves to the writer address; lock and unlock take a fresh writer epoch. **Scoped certificates** (`concord/writer-cert-scoped`, `rights` be8, `rcert` delivery and write tags) cover reactions with Add Reactions, calls with Connect, deletions always, never posts. **Sealed history**: kind-3321 seal pages on the read plane, a top-level ledger `seal` (`page`, `read`, `until`, `run`, `count`). **Quiet spans**: the read address holds nothing from a Locked run's start + 10 min to the first non-Locked window; wraps there are dropped unopened. The judge gains "a post at a writer address while the read address takes posts stands only at or past its window's start". | Yes. | Quartz: `WriterWindow.locked`, `Entry.locked` (only boolean `true`); `ConcordHistorySeal` + `WritersLedgerDoc.parseSeal` (invalid seal kept verbatim in `extra`); `quietSpans()`, `liveRunStart()`, `readAddressQuiet`, `readAddressGated`, `readRange`, `ridesWriterAddress(kind, ms)`, `writerBit`, `SCOPED_BITS`; scoped certificate digest/sign/verify (spec vector), `rcert` parse in `ChannelDelivery.scopedCerts` and on rumors (`rcertOf`/`rcertTag`); `writeStandsAt` and the full judge `ConcordWritersLedger.stands` (Vector `Judge`, Armada `writerJudge`) with a cacheable `CertificateClaim`; `ConcordSealPageEvent` (kind 3321) + `ConcordSealPage` (content codec, 300-id pagination, wrap/open as the plane). Amethyst: the session judges every write of a restricted Channel, at the read address too, through `stands`, and drops quiet-span wraps unopened. |
| `523b67b` | CORD-03 §2, §3 | **Public Channel `history`**: `[[epoch, "<plane secret hex>"], …]` (≤ 128, oldest dropped) in the plain metadata; readers page back across those planes. While `@everyone` reads the history (legacy Roster: always), a Manage Channels holder publishes each private epoch when making a Private Channel public, and, after a Refounding, each past root epoch whose plane holds anything. | Yes. | Quartz: `ConcordChannelHistory` (parse, cap, merge, `withHistory`), `ConcordChannel.history`, `everyoneReadsHistory`, `everyoneLocked`. Amethyst: `defineChannel(…, history)`, publicize publishes `privateEraHistory`, a Refounding publishes `pastRootHistory` (`ConcordPrivateChannels.pastRootHistoryEditions`, empty planes skipped), every reader subscribes and decrypts the published planes (`historicalChannelPlanes(…, published)`), `amy concord read --history`. |
| `37f1ff1` | CORD-02 §5 | A joiner that never saw the Refounding honors the earliest Guestbook snapshot in the epoch from an npub allowed to rotate, lower npub breaking a tie. | No: we neither write nor read Guestbook snapshots (pre-existing gap). | Nothing. |
| `7e4eb23` | CORD-02 App. B, examples §2.11, §5.3, §5.4 | Kind 3321 registered; examples for seal pages, scoped certificates, the sealed ledger. | Yes (registry). | `EventFactory`, `KindNames`. |

## Armada notes

- Armada's writer-address rule also checks the window start (`channelJudges.ts` `byLedger`:
  `open && m.ms >= start`), so our judge matches it.
- Armada drops a gated read-address wrap by `wrap.created_at * 1000` in a quiet span, or wholly
  below the seal's `until` unless a walked seal page names it (`chat.ts`). We apply the quiet-span
  gate only: Amethyst doesn't walk seal pages yet, and gating below `until` without the walk would
  hide the pre-lock history it seals.
- Armada stops subscribing the read address while Locked. We keep it (history paging reads it), and
  the quiet-span gate drops what lands there.

## Audit follow-ups (coverage review against 7e4eb23)

A coverage review found conformance gaps older than this resync; what was closed:

- **Tenure writing** (CORD-04 §6, §9). `ConcordTenure.next` builds the sealer's next Tenure of a
  member (highest Role's rank key, the union of the member's Role bits intersected with what a
  non-owner sealer holds above them, every standing Control head the member authored, Roster and
  Banlist first; entries pruned to still-held heads, accumulated, capped at 16 entries and 512
  heads). Amethyst and `amy` write it before every ban, Kick strip and role-dropping Grant on Roles
  v2. Before this, banning a staffer who authored editions unmade their Channels, Roles and pins
  for every reader.
- **Lifting a Ban** (CORD-04 §6). `ConcordBanLift.bannedAt` dates the Ban (the newest admissible
  Banlist edition naming the member), and `departureOwed` decides the Kick. Unban writes that Kick
  (`ms` "0") before the Banlist edition.
- **Roles v2 writes.** `amy concord create --roles-v2` (the owner's `@everyone`), marked Grants on
  v2, the strip on a v2 Kick, the strip alongside a ban. A v2 Private Channel (sealed) is still
  refused, explicitly and under test (`ConcordRolesV2WriteTest`).
- **Vectors.** Every Appendix A.6 vector is now asserted (`ConcordAppendixAVectorTest`, which also
  adds `wrapOwnerKey`). Armada's `owner_list`, `writer_duty`, `roster_fuzz` and `channel_fuzz`
  fixtures are imported (`RankedRosterFixtureTest`, `VectorFuzzFixtureTest`; the fuzzers' floored
  slices aren't compared, and the channel fuzzer is compared on id, name and privacy only, since
  Quartz folds no Categories, topics or channel categories).

## Gaps left open

1. **Writing in a restricted Channel.** Amethyst and `amy` don't adopt writer keys, mint writer
   epochs, lock or unlock, or post at writer addresses; both still write legacy communities. A
   Locked Channel can only come from Armada today, so lockdown is covered by quartz unit tests and
   Armada's fixtures, not by an amy ↔ app or amy ↔ Armada run.
2. **Seal walk.** We parse the seal and seal pages but don't fetch pages by id or replace the
   read-address history below `until` with the sealed ids.
3. **History duty timing.** We publish `history` from the actor who made the change, at once; the
   spec's "after a random delay" for other managers, and publishing past root epochs a writer
   entry was minted under, aren't done.
4. **Reactions after a demotion.** A reaction that already landed in LocalCache stays counted if its
   author later loses Add Reactions; only new ones are held back.
5. **Guestbook snapshots** (CORD-02 §5): never implemented, so a Refounding writes none (kind 3312).
6. **Tenure on Role edits.** A Role edit that lowers bits or rank, or deletes a Role, reduces every
   holder's authority and owes each a Tenure; only Grants, Kicks and bans write one. A strip whose
   sealer lacks some of the member's bits is sealed partially instead of refused, and the "never
   re-seal over an unseen edition" rule isn't checked.
7. **Wrap-owner keys.** `wrapOwnerKey` derives the spec key, but wraps still carry a random `p`.
8. **Categories** (CORD-03 §4) aren't folded.

## Tests

- Quartz: `LockedChannelTest` (scoped-certificate spec vector, `rcert`, `locked` flag forms, seal
  parse and carry, quiet spans, `readRange`, the judge in Locked, unlocked, reopened and quiet
  windows), `ConcordSealPageTest`, `ConcordChannelHistoryTest`,
  `RankedRosterFixtureTest.aReactionCountsOnlyWhileItsAuthorMayReactThere`.
- Amethyst: `ConcordPrivateChannelsTest` (publicize publishes the private era; a Refounding's past
  root lands once, empty planes skipped), `ConcordRolesV2FixtureSessionTest` (the read address of a
  restricted Channel judged by its ledger), `cli/tests/concord/concord-headless.sh` 13–14.
- Audit follow-ups: `ConcordTenureTest`, `ConcordBanLiftTest`, `ConcordAppendixAVectorTest`,
  `VectorFuzzFixtureTest`, `RankedRosterFixtureTest` (owner list, writer duty),
  `ConcordRolesV2WriteTest.aBanWritesTheTenureThatKeepsWhatTheBannedModDecided`, and
  `concord-headless.sh` 15–19 (v2 create/grant, ban and Kick with Tenure, the unban's departure,
  disappearing messages).
