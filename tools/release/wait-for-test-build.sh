#!/usr/bin/env bash
# Waits until Test/Build (.github/workflows/build.yml) has passed its Linux jobs on a commit of
# main: the linters, assemble, the JVM suite and the Linux Native suite. The release tags only a
# commit they passed on. It doesn't wait for test-apple: the release job runs the Apple tests
# itself, on the macOS runner it already holds, so a second macOS runner is never on its path.
#
#   tools/release/wait-for-test-build.sh <sha> [--no-wait]
#
# With --no-wait it fails only if a required job has already failed, and otherwise returns at
# once: the release checks that before its slow links, and waits for real before the tag.
# Needs GH_TOKEN (actions: read) and GITHUB_REPOSITORY, as in a workflow.
set -euo pipefail

if [[ $# -lt 1 || $# -gt 2 || ( $# -eq 2 && "$2" != "--no-wait" ) ]]; then
    echo "usage: $0 <sha> [--no-wait]" >&2
    exit 2
fi
sha="$1"
wait=true
[[ "${2:-}" != "--no-wait" ]] || wait=false

required=(build test-jvm test-linux-native)
errors=0

# Prints the newest Test/Build run on the commit (id, status, url), then one line per job of
# its latest attempt (name, status, conclusion). Prints nothing when the commit has no run.
fetch() {
    local run
    run="$(gh api "repos/$GITHUB_REPOSITORY/actions/workflows/build.yml/runs?branch=main&head_sha=$sha&per_page=1" \
        --jq '.workflow_runs[0] // empty | [.id, .status, .html_url] | @tsv')" || return 1
    [[ -n "$run" ]] || return 0
    echo "$run"
    gh api "repos/$GITHUB_REPOSITORY/actions/runs/${run%%$'\t'*}/jobs?per_page=100" \
        --jq '.jobs[] | [.name, .status, (.conclusion // "none")] | @tsv'
}

while true; do
    # API failures are retried: one outage shouldn't end a release that took an hour to build.
    if ! state="$(fetch)"; then
        errors=$((errors + 1))
        if ((errors >= 5)); then
            echo "::error::The GitHub API failed 5 times in a row; re-run this job."
            exit 1
        fi
        sleep 30
        continue
    fi
    errors=0
    run="$(head -n 1 <<< "$state")"
    jobs="$(tail -n +2 <<< "$state")"

    if [[ -z "$run" ]]; then
        echo "::error::Test/Build has no run on $sha (pushes made by GitHub Actions start none). While main is still at that commit, run Test/Build on main from the Actions tab, then re-run this job."
        exit 1
    fi
    IFS=$'\t' read -r _ run_status url <<< "$run"

    pending=()
    for name in "${required[@]}"; do
        line="$(awk -F'\t' -v n="$name" '$1 == n' <<< "$jobs")"
        if [[ -z "$line" ]]; then
            if [[ "$run_status" == "completed" ]]; then
                echo "::error::Test/Build has no '$name' job on $sha: $url. Did build.yml rename it? Update this script."
                exit 1
            fi
            pending+=("$name")
            continue
        fi
        IFS=$'\t' read -r _ job_status conclusion <<< "$line"
        if [[ "$job_status" != "completed" ]]; then
            pending+=("$name")
        elif [[ "$conclusion" != "success" ]]; then
            echo "::error::Test/Build's '$name' job ended '$conclusion' on $sha: $url. Fix or re-run it, then re-run this job."
            exit 1
        fi
    done

    if ((${#pending[@]} == 0)); then
        echo "Test/Build's ${required[*]} passed on $sha: $url"
        exit 0
    fi
    if [[ "$wait" == false ]]; then
        echo "Test/Build hasn't finished ${pending[*]} on $sha yet, and nothing has failed: $url"
        exit 0
    fi
    echo "Waiting for Test/Build's ${pending[*]}: $url"
    sleep 60
done
