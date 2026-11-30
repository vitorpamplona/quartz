@../AGENTS.md

# Claude Code specifics

Every project rule lives in the root `AGENTS.md`, imported above, so Claude Code and
Codex follow the same guidance. Add new rules there, not here; this file only
holds what is specific to Claude Code.

- **Hooks** (`.claude/settings.json`): before any `git push` or PR tool call, the
  shared scripts in `tools/agent-hooks/` run spotless and the agent-config check, and
  block the call on failure. A Stop hook runs `./gradlew spotlessApply` when Kotlin
  files changed. On Claude Code on the web,
  `session-start.sh` runs the shared `tools/agent-hooks/setup-env.sh` (proxy, TLS, JDK 25, the
  Android SDK, the Gradle distribution, `core.hooksPath`) and exports its env vars to the session.
- **Skills** load from `.claude/skills/`; each one is also invocable as `/<name>`.
