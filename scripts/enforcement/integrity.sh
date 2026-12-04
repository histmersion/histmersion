#!/usr/bin/env bash
set -euo pipefail

usage="usage: integrity.sh signatures|base-rules|base-canaries <base checkout> <head checkout> <base sha> <head sha> [<base branch>]"
step="${1:?$usage}"
base="$(cd "${2:?$usage}" && pwd)"
head="$(cd "${3:?$usage}" && pwd)"
base_sha="${4:?$usage}"
head_sha="${5:?$usage}"
base_branch="${6:-${GITHUB_BASE_REF:-}}"
scripts="$base/scripts/enforcement"
policy="$base/.github/enforcement"
signed_branch=master

changed_enforcement_paths() {
  local file prefix
  git -C "$head" diff --name-only "$base_sha...$head_sha" | while IFS= read -r file; do
    while IFS= read -r prefix; do
      [ -n "$prefix" ] || continue
      case "$file" in
        "$prefix"*) echo "$file" ;;
      esac
    done < "$policy/paths"
  done | sort -u
}

case "$step" in
  signatures)
    if [ -n "$base_branch" ] && [ "$base_branch" != "$signed_branch" ]; then
      echo "the pull request goes into $base_branch: only a batch into $signed_branch needs the owner's enforcement signature"
      exit 0
    fi
    cd "$head"
    "$scripts/verify-signatures.sh" "$policy" "$base_sha" "$head_sha"
    ;;
  base-rules)
    "$scripts/overlay.sh" "$base" "$head"
    cd "$head"
    scripts/enforcement/format-check.sh
    npm ci --no-audit --no-fund --ignore-scripts
    sbt -Dhistmersion.verify.fresh=true -batch "testOnly *"
    scripts/enforcement/build-canaries.sh
    ;;
  base-canaries)
    changed="$(changed_enforcement_paths)"
    if [ -z "$changed" ]; then
      echo "the pull request changes no enforcement path: its enforcement is the base branch's"
      exit 0
    fi
    printf 'the pull request changes enforcement paths:\n%s\n' "$changed"
    if ! git -C "$head" merge-base --is-ancestor "$base_sha" "$head_sha"; then
      echo "::error::a pull request that changes enforcement paths must be rebased on the base branch first, so the base branch's canaries meet its rules"
      exit 1
    fi
    base_canaries="$base/modules/enforcement-canaries/canaries"
    head_canaries="$head/modules/enforcement-canaries/canaries"
    mkdir -p "$head_canaries"
    cp -R "$base_canaries/." "$head_canaries/"
    log="$(mktemp)"
    cd "$head"
    find target -type d -name test-reports -prune -exec rm -rf {} + 2> /dev/null || true
    set +e
    sbt --server -batch "enforcement-canaries/testOnly *" 2>&1 | tee "$log"
    suite=${PIPESTATUS[0]}
    scripts/enforcement/build-canaries.sh 2>&1 | tee -a "$log"
    builds=${PIPESTATUS[0]}
    set -e
    reports="$(find target -type d -path '*/enforcement-canaries/test-reports' 2> /dev/null | head -n 1 || true)"
    if [ -z "$reports" ]; then
      echo "::error::the canary suite wrote no test report: nothing proves the base branch's canaries ran"
      exit 1
    fi
    "$scripts/canary-coverage.py" "$base_canaries" "$reports" "$log"
    [ "$suite" -eq 0 ] && [ "$builds" -eq 0 ]
    ;;
  *)
    echo "$usage" >&2
    exit 2
    ;;
esac
