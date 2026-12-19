#!/usr/bin/env bash
set -euo pipefail

usage="usage: integrity.sh signatures|base-rules|base-rules-suites|base-rules-builds|base-canaries <base checkout> <head checkout> <base sha> <head sha> [<base branch>|<suites: server|others>]"
step="${1:?$usage}"
base="$(cd "${2:?$usage}" && pwd)"
head="$(cd "${3:?$usage}" && pwd)"
base_sha="${4:?$usage}"
head_sha="${5:?$usage}"
base_branch="${6:-${GITHUB_BASE_REF:-}}"
scripts="$base/scripts/enforcement"
policy="$base/.github/enforcement"
signed_branch=master
rules_path=modules/enforcement-rules
canaries_path=modules/enforcement-canaries/canaries

from_head() {
  local tree="$1" path="$2"
  rm -rf "${tree:?}/$path"
  if git -C "$head" cat-file -e "$head_sha:$path" 2> /dev/null; then
    git -C "$tree" checkout -q "$head_sha" -- "$path"
  fi
}

test_reports() {
  (cd "$1" && find "$PWD/target" -type d -path '*/enforcement-canaries/test-reports' 2> /dev/null | head -n 1) || true
}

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
    scripts/enforcement/suites.sh all
    scripts/enforcement/build-canaries.sh
    ;;
  base-rules-suites)
    "$scripts/overlay.sh" "$base" "$head"
    cd "$head"
    npm ci --no-audit --no-fund --ignore-scripts
    scripts/enforcement/suites.sh "${6:?$usage}"
    ;;
  base-rules-builds)
    "$scripts/overlay.sh" "$base" "$head"
    cd "$head"
    scripts/enforcement/format-check.sh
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
    base_canaries="$base/$canaries_path"
    work="$(mktemp -d)"
    judge="$work/judge"
    trap 'git -C "$head" worktree remove --force "$judge" > /dev/null 2>&1 || true; rm -rf "$work"' EXIT
    git -C "$head" worktree add -q --detach "$judge" "$head_sha"
    "$scripts/overlay.sh" "$base" "$judge"
    from_head "$judge" "$rules_path"
    from_head "$judge" "$canaries_path/compile"
    mkdir -p "$judge/$canaries_path/compile"
    cp -R "$base_canaries/compile/." "$judge/$canaries_path/compile/"
    judged_canaries="$work/judged-canaries"
    cp -R "$base_canaries" "$judged_canaries"
    rm -rf "$judged_canaries/builds"
    echo "the base branch's canary suite and build judge the pull request's compiler rules in $judge"
    judge_log="$work/judge.log"
    set +e
    (cd "$judge" && sbt --server -batch "enforcement-canaries/testOnly *") 2>&1 | tee "$judge_log"
    judged=${PIPESTATUS[0]}
    set -e

    head_canaries="$head/$canaries_path"
    mkdir -p "$head_canaries"
    cp -R "$base_canaries/." "$head_canaries/"
    echo "the pull request's build runs the base branch's canaries and, with the base branch's script, its build canaries"
    log="$work/head.log"
    (cd "$head" && find target -type d -name test-reports -prune -exec rm -rf {} + 2> /dev/null) || true
    set +e
    (cd "$head" && sbt --server -batch "enforcement-canaries/testOnly *") 2>&1 | tee "$log"
    suite=${PIPESTATUS[0]}
    "$scripts/build-canaries.sh" "$head" 2>&1 | tee -a "$log"
    builds=${PIPESTATUS[0]}
    set -e

    covered=0
    judge_reports="$(test_reports "$judge")"
    if [ -z "$judge_reports" ]; then
      echo "::error::the base branch's canary suite wrote no test report: nothing proves the base branch's canaries ran"
      covered=1
    else
      echo "under the base branch's canary suite and build:"
      "$scripts/canary-coverage.py" "$judged_canaries" "$judge_reports" "$judge_log" || covered=1
    fi
    reports="$(test_reports "$head")"
    if [ -z "$reports" ]; then
      echo "::error::the pull request's canary suite wrote no test report: nothing proves the base branch's canaries ran"
      covered=1
    else
      echo "under the pull request's build:"
      "$scripts/canary-coverage.py" "$base_canaries" "$reports" "$log" || covered=1
    fi
    [ "$covered" -eq 0 ] && [ "$judged" -eq 0 ] && [ "$suite" -eq 0 ] && [ "$builds" -eq 0 ]
    ;;
  *)
    echo "$usage" >&2
    exit 2
    ;;
esac
