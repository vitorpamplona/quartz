## What and why

<!-- What this changes and why. Link the NIP, spec or issue. -->

## Public API

<!-- From `git diff main -- 'quartz/*api/'` (refresh with `./gradlew updateKotlinAbi`):
     "none", "added only" (a minor), or the removed/changed lines and their deprecation path
     (AGENTS.md › Versioning). A breaking change waits for a major. -->

## Tests

<!-- What you ran and what it showed. The pre-push hook (`git-hooks/pre-push`) is CI's build and
     test-jvm list; relay-server or store changes also need `:quartz:relay:testAndroidHostTest :quartz:store-sqlite:testAndroidHostTest`. -->

## Checklist

- [ ] Conventional commit titles (`feat:`, `fix:`, …; `!` only for a planned major)
- [ ] New or changed kinds follow `event-class-anatomy.md` and pass `event-pattern-audit.py <package>`
- [ ] Public API changes are reflected in `quartz/CLIENT.md` and `quartz/agent-skill/quartz/`
- [ ] New dependencies: license read and stated here (AGENTS.md › Dependency licensing)
