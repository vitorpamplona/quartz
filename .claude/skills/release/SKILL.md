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

What the workflow does: links each Apple framework in its own macOS job and combines them into
the XCFramework, waits for `Test/Build` (`build.yml`) to pass on the same commit (it runs no tests
of its own), commits `Package.swift` (and `VERSION_NAME`) with `tools/release/prepare-release.sh`
on that commit, tags it `v<version>`, opens the GitHub release with the zip, merges that commit
into `main` (which may have moved meanwhile) and publishes to Nostr + Blossom, reusing the build
job's build cache. GitHub Actions must be allowed to push to `main`.

## 3. When a job fails

- `Test/Build` failed or was cancelled on that commit: re-run it, then re-run the release's
  `tested` job.
- Only one release waits behind a running one: a third version bump in that window cancels the
  waiting run, so that version is never released by its push; run it from the Actions tab if it
  should exist.
- The `nostr` job publishes with Magpie's `publishToNostr` from the tag; if only it fails, re-run
  it. It needs `MAGPIE_BUNKER`, a NIP-46 `bunker://` URI for the release key that
  `vitorpamplona.com/.well-known/nostr.json` names as `releases` (the signer approves each
  release, and the job waits for it). A Nostr release is immutable: a version already published
  there fails the job.
- `gradle/magpie.lock` pins the release key and files of crypto-kmp, libschnorr256k1-kotlin and
  negentropy-kmp. A lock failure means a key or a release changed: ask before editing it.
