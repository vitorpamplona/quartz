#!/bin/bash
# Session start hook for Claude Code on the web: runs the build-environment setup every agent
# shares (tools/agent-hooks/setup-env.sh) and hands its env vars to the session.
set -euo pipefail

# Only run in remote (web) environments
if [ "${CLAUDE_CODE_REMOTE:-}" != "true" ]; then
  exit 0
fi

QUARTZ_AGENT_SETUP=1 AGENT_ENV_FILE="${CLAUDE_ENV_FILE:-}" \
  "$CLAUDE_PROJECT_DIR/tools/agent-hooks/setup-env.sh"
