---
name: release
description: Releasing Quartz: bumping VERSION_NAME in gradle.properties, choosing patch/minor/major from the commits and the quartz/*/api/ ABI dump diff, the release.yml workflow (XCFramework, Package.swift, tag, Nostr + Blossom via Magpie) and re-running its failed jobs.
---

# Releasing Quartz

Versioning rules (what counts as breaking, deprecations, how often minors and majors go out)
are in AGENTS.md › Versioning. This skill is the mechanics.

## 1. Pick the version

```bash
last=$(git describe --tags --abbrev=0 --match 'v*' origin/main)
git log --oneline "$last"..origin/main            # a `!` commit (refactor!:, BREAKING CHANGE:) means a major
git diff --stat "$last" origin/main -- 'quartz/*api/'   # the public API since the last release
git diff "$last" origin/main -- 'quartz/*api/' | grep '^-[^-]'   # removed or changed lines: binary breaks
```

Each module dumps its own API in `quartz/<module>/api/`. A file that moved between modules moves
its lines from one dump to another, which this diff shows as removed and added; it breaks no one
(same FQN, and `quartz` depends on every module), so check a removed line against the other dumps
before calling it a break. The first release after the module split (its last tag has the one
`quartz/api/` dump) uses `python3 tools/modules/abi-union-check.py "$last"` instead: it lists
every class, member or klib declaration the modules lost.

- Only added lines in the dumps and no `!` commit: a **minor** (new API) or a **patch**
  (fixes only, no dump change).
- A removed or changed dump line is a break for compiled dependents (marmot-kmp, cordn-kmp,
  Amethyst). Between majors it must ship as a deprecation instead; a major is planned in a
  tracking issue (AGENTS.md › Versioning).
- A release tag older than the dumps has no `quartz/api/`; read the commits then.
- Every module is released at the same `VERSION_NAME`, each as its own Magpie release event
  (`quartz`, `quartz-core`, `quartz-nips`, …), so the signer approves one event per module.

## 2. Release

Merge a PR that sets `VERSION_NAME=X.Y.Z` in `gradle.properties`: the push to `main` starts the
`Release` workflow (`.github/workflows/release.yml`), which releases `X.Y.Z` when `VERSION_NAME`
changed and `vX.Y.Z` isn't tagged yet. It can also be run from the Actions tab on `main`, with the
version.

**Never push the tag by hand**: Swift Package Manager reads `Package.swift` at the tag, so it must
already name that release's `QuartzKit.xcframework.zip` and checksum.

What the workflow does, all in one `release` job on one macOS runner (a macOS runner can take
hours to start, so it never asks for a second one): runs the Apple tests, links the three Apple
frameworks into the XCFramework and smoke-tests it from Swift, compiles every publication, waits
for `Test/Build`'s Linux jobs (`build.yml`: `build`, `test-jvm`, `test-linux-native`, through
`tools/release/wait-for-test-build.sh`) to pass on the same commit, commits `Package.swift` (and
`VERSION_NAME`) with `tools/release/prepare-release.sh` on that commit, tags it `v<version>`, opens
the GitHub release with the zip, merges that commit into `main` (which may have moved meanwhile)
and publishes to Nostr + Blossom from the tag. GitHub Actions must be allowed to push to `main`.

## 3. When a job fails

- `Test/Build` failed or was cancelled on that commit: re-run it, then re-run the `release` job.
- Re-running the `release` job after it pushed the tag (the GitHub release or the Nostr publish
  failed) keeps that tag: it skips the tests and the links, takes the zip the tag names from the
  earlier attempt's artifact, and does only the steps after the tag. A release commit that
  doesn't merge into `main` only warns: merge it by hand.
- A `release` job that fails or times out before the tag starts over on a re-run (tests, links
  and all). A re-run also keeps the workflow file its run started with, so after a fix to
  `release.yml` (a longer `timeout-minutes`, say) run the release again from the Actions tab on
  `main`, with the version, instead of re-running the old run.
- Only one release waits behind a running one: a third version bump in that window cancels the
  waiting run, so that version is never released by its push; run it from the Actions tab if it
  should exist.
- The `Publish to Nostr` step runs Magpie's `publishToNostr` from the tag. It needs
  `MAGPIE_BUNKER`, a NIP-46 `bunker://` URI for the release key that
  `vitorpamplona.com/.well-known/nostr.json` names as `releases` (the signer approves each
  release, and the step waits for it). A Nostr release is immutable: a version already published
  there fails the job.
- `gradle/magpie.lock` pins the release key and files of crypto-kmp, libschnorr256k1-kotlin and
  negentropy-kmp. A lock failure means a key or a release changed: ask before editing it.
