# Catallax (`com.vitorpamplona.quartz.catallax`)

[Catallax](https://catallax.network) is contract work over Nostr: a patron posts a task, an
arbiter holds the escrow and judges the result, a worker does it. The spec is an unmerged NIP,
[nostr-protocol/nips#1714](https://github.com/nostr-protocol/nips/pull/1714) ("NIP-3400"). These
classes follow the draft and what grantless.org, canvasstr.org and Gleaner publish, as seen on
2026-12-28 on relay.grantless.org.

| Kind | Class | Shape |
|---|---|---|
| 33401 | `task/CatallaxTaskEvent` | addressable; content JSON `{title, description, requirements, deadline}`; `p` patron, arbiter, worker; `a` the arbiter's 33400 service; `amount` in sats; `status`; `t`; `r`; `e` escrow zap receipts; and, from the apps, `funding_type` and `goal` (the NIP-75 zap goal that crowdfunds it) |

- Kind 33401 is also NIP-101e's exercise template (`experimental/fitness/workout/ExerciseTemplateEvent`).
  `EventFactory` picks `CatallaxTaskEvent` when `CatallaxTaskEvent.isCatallaxTask(tags)` matches
  (a known `status` or `funding_type`, or `t=catallax`) and the exercise template otherwise.
- The apps also write `campaign`, `target`, `rate`, `payout` and `since`, which nothing documents;
  they are kept in the tags but not read.
- Not here yet: the arbiter announcement (33400) and the task conclusion (3402).
