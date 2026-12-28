---
name: release
description: Releasing Quartz: bumping VERSION_NAME in gradle.properties, choosing patch/minor/major from the commits and the quartz/api/ ABI dump diff, the release.yml workflow (XCFramework, Package.swift, tag, Nostr + Blossom via Magpie) and re-running its failed jobs.
---

# Releasing Quartz

Versioning rules (what counts as breaking, deprecations, how often minors and majors go out)
are in AGENTS.md › Versioning. This skill is the mechanics.

## 1. Pick the version

```bash
last=$(git describe --tags --abbrev=0 --match 'v*' origin/main)
git log --oneline "$last"..origin/main            # a `!` commit (refactor!:, BREAKING CHANGE:) means a major
git diff --stat "$last" origin/main -- quartz/api/   # the public API since the last release
git diff "$last" origin/main -- quartz/api/ | grep '^-[^-]'   # removed or changed lines: binary breaks
```

- Only added lines in `quartz/api/` and no `!` commit: a **minor** (new API) or a **patch**
  (fixes only, no dump change).
- A removed or changed dump line is a break for compiled dependents (marmot-kmp, cordn-kmp,
  Amethyst). Between majors it must ship as a deprecation instead; a major is planned in a
  tracking issue (AGENTS.md › Versioning).
- A release tag older than the dumps has no `quartz/api/`; read the commits then.

## 2. Release

Merge a PR that sets `VERSION_NAME=X.Y.Z` in `gradle.properties`: the push to `main` starts the
`Release` workflow (`.github/workflows/release.yml`), which releases `X.Y.Z` when `VERSION_NAME`
changed and `vX.Y.Z` isn't tagged yet. It can also be run from the Actions tab on `main`, with the
version.

**Never push the tag by hand**: Swift Package Manager reads `Package.swift` at the tag, so it must
already name that release's `QuartzKit.xcframework.zip` and checksum.

What the workflow does, in three jobs that hand their files on as artifacts of the run:

1. `build`, the only macOS job (a macOS runner can take hours to start, so it never asks for a
   second one): runs the Apple tests, links the three Apple frameworks into the XCFramework and
   smoke-tests it from Swift, builds every publication, and keeps the zip (`QuartzKit.xcframework`)
   and the publications (`magpie-repo`). Nothing is public yet.
2. `tag`, on Linux: waits for `Test/Build`'s Linux jobs (`build.yml`: `build`, `test-jvm`,
   `test-linux-native`, through `tools/release/wait-for-test-build.sh`) to pass on the same commit,
   commits `Package.swift` (and `VERSION_NAME`) with `tools/release/prepare-release.sh` on that
   commit, tags it `v<version>`, opens the GitHub release with the zip, and merges that commit into
   `main` (which may have moved meanwhile). GitHub Actions must be allowed to push to `main`.
3. `publish`, on Linux: signs and uploads the kept publications to Nostr + Blossom. It compiles
   nothing.

## 3. When a job fails

Use **Re-run failed jobs**, not "Re-run all jobs": the jobs that passed stay done and their artifacts
are kept (90 days by default). A full re-run of a tagged version stops at `check-version`.

- `publish` failed because nobody answered the signer: re-run it when the signer is at hand. It
  takes a few minutes on a Linux runner and publishes the files already built.
- `Test/Build` failed or was cancelled on that commit: re-run it, then the failed `tag` job. If it
  had already failed when `build` started, `build` stopped before its slow steps: re-run that.
- `tag` failed after it pushed the tag (the GitHub release, say): the re-run keeps that tag and does
  what is left. A release commit that doesn't merge into `main` only warns: merge it by hand.
- `build` failed or timed out: it starts over on a re-run (tests, links and all).
- A re-run keeps the workflow file its run started with, so after a fix to `release.yml` run the
  release again from the Actions tab on `main`, with the version, if it isn't tagged yet.
- Only one release waits behind a running one: a third version bump in that window cancels the
  waiting run, so that version is never released by its push; run it from the Actions tab if it
  should exist.
- `publish` runs Magpie's `publishToNostr` from the tag, without the task that builds the
  publications (`-x`). It needs `MAGPIE_BUNKER`, a NIP-46 `bunker://` URI for the release key that
  `vitorpamplona.com/.well-known/nostr.json` names as `releases` (the signer approves each
  release; Magpie waits about two minutes for it). A Nostr release is immutable: a version already
  published there fails the job.
- `gradle/magpie.lock` pins the release key and files of crypto-kmp, libschnorr256k1-kotlin and
  negentropy-kmp. A lock failure means a key or a release changed: ask before editing it.
