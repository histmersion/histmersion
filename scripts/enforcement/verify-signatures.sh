#!/usr/bin/env bash
set -euo pipefail

policy="$1"
base="$2"
head="$3"

paths_file="$policy/paths"
fingerprints_file="$policy/owner-fingerprints"
key_file="$policy/owner-key.asc"

if [ ! -s "$fingerprints_file" ] || [ ! -s "$key_file" ]; then
  echo "::warning::the base branch names no enforcement key yet ($fingerprints_file, $key_file): signatures are not checked until the owner adds them"
  exit 0
fi

gnupg_home="$(mktemp -d)"
export GNUPGHOME="$gnupg_home"
gpg --batch --quiet --import "$key_file"

mapfile -t prefixes < <(grep -v '^[[:space:]]*$' "$paths_file")
mapfile -t allowed < <(grep -v '^[[:space:]]*$' "$fingerprints_file" | tr -d ' ' | tr '[:lower:]' '[:upper:]')

touches_enforcement() {
  local commit="$1" file prefix
  while IFS= read -r file; do
    for prefix in "${prefixes[@]}"; do
      case "$file" in
        "$prefix"*) return 0 ;;
      esac
    done
  done < <(git diff-tree --no-commit-id --name-only -r "$commit")
  return 1
}

signed_by_owner() {
  local commit="$1" status fingerprint
  status="$(git verify-commit --raw "$commit" 2>&1 || true)"
  for fingerprint in "${allowed[@]}"; do
    if printf '%s\n' "$status" | grep -E "^\[GNUPG:\] VALIDSIG " | grep -qF "$fingerprint"; then
      return 0
    fi
  done
  return 1
}

failures=0
for commit in $(git rev-list --reverse "$base..$head"); do
  if touches_enforcement "$commit"; then
    if signed_by_owner "$commit"; then
      echo "ok   $commit changes enforcement code and carries the owner's enforcement signature"
    else
      echo "::error::$commit changes enforcement code without the owner's enforcement signature (rewrite/enforcement.md §8.3)"
      failures=$((failures + 1))
    fi
  fi
done

rm -rf "$gnupg_home"
[ "$failures" -eq 0 ]
