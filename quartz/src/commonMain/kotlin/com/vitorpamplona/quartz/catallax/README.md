# Catallax (`com.vitorpamplona.quartz.catallax`)

[Catallax](https://catallax.network) is contract work over Nostr: a patron posts a task, an
arbiter holds the escrow and judges the result, a worker does it. The spec is an unmerged NIP,
[nostr-protocol/nips#1714](https://github.com/nostr-protocol/nips/pull/1714) ("NIP-3400"). These
classes follow the draft and what grantless.org, canvasstr.org, Gleaner and rfp.land publish, as
seen on 2026-12-29 on relay.grantless.org.

| Kind | Class | Shape |
|---|---|---|
| 33400 | `arbiter/CatallaxArbiterEvent` | addressable; content JSON `{name, about, policy_text, policy_url}`; `p` the arbiter; `fee_type` (`flat`, `percentage`) and `fee_amount` (sats, or a fraction from 0 to 1); `min_amount`, `max_amount` in sats; `t`; `r` |
| 33401 | `task/CatallaxTaskEvent` | addressable; content JSON `{title, description, requirements, deadline}`; `p` patron, arbiter, worker; `a` the arbiter's 33400 service; `amount` in sats; `status`; `t`; `r`; `e` escrow zap receipts, bids and the conclusion; and, from the apps, `funding_type`, `goal` (the NIP-75 zap goal that crowdfunds it) and the curation-campaign tags `target`, `campaign`, `rate`, `payout`, `since` |
| 3402 | `conclusion/CatallaxTaskConclusionEvent` | regular; content JSON `{resolution_details}`; `resolution` (`successful`, `rejected`, `cancelled`, `abandoned`); `a` the task; `p` patron, arbiter, worker; unmarked `e` the payout's zap receipts and the task version; and, from the apps, `contribution` (with an `e` marked `contribution`), `campaign_final`, `payment`, `amount` |

- `p` roles: the draft names the patron, the arbiter and the worker by position; rfp.land writes
  the role in the fourth slot (`["p", <key>, "", "patron"]`). `tags/ParticipantTag`'s
  `participant(role)` reads the marker first and falls back to the position when no `p` is marked.
- `e` markers (`tags/MarkedEventTag`): `zap`, `nutzap`, `bid`, `conclusion`, `contribution`, or
  none (canvasstr.org).
- Kind 33401 is also NIP-101e's exercise template (`experimental/fitness/workout/ExerciseTemplateEvent`)
  and onelasttab's game listing. `EventFactory` picks `CatallaxTaskEvent` when
  `CatallaxTaskEvent.isCatallaxTask(tags)` matches (a known `status` or `funding_type`, or
  `t=catallax`), the exercise template when `ExerciseTemplateEvent.isExerciseTemplate(tags)` does
  (`format_units` or `equipment`), and `UnrecognizedKind33401Event` otherwise.
- Bids (`bid/CatallaxBid`): rfp.land's workers bid with a NIP-22 comment (kind 1111) on the task
  carrying `["bid", <amount>, "sat"]` and `["eta", <unix>]`. `CommentEvent.catallaxBid()` reads
  them; `CatallaxBid.build` writes one.
- Moving a task along: `CatallaxTaskEvent.update(current, status, worker, addFundingReceipts, …)`
  builds the next version, keeping every tag it does not rewrite (another app's campaign tags, a
  zap goal) and writing the `p` tags with role markers in the draft's order.
- Kind 3402 is also wot-pay's payment request. `EventFactory` picks `CatallaxTaskConclusionEvent`
  when `isCatallaxConclusion(tags)` matches (a known `resolution`, or an `a` to a 33401) and
  `conclusion/UnrecognizedKind3402Event` otherwise.
- No app documents the curation-campaign tags; their KDoc gives the meaning inferred from the
  events (`task/tags/CurationTags.kt`, `task/tags/TargetTag.kt`).
- Funding: the draft has the patron pay the arbiter and cite the zap receipt (`e` marked `zap`).
  `escrowToArbiter(arbiter)` adds a NIP-57 zap split so every zap on the task pays the arbiter and
  its receipt names the task; `CatallaxTaskEvent.zapsFundEscrow()` says whether zapping a task
  funds its escrow (all splits to the arbiter, or no splits and the patron is the arbiter).
