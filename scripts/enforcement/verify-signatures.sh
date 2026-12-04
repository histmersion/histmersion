#!/usr/bin/env bash
set -euo pipefail

policy="$1"
base="$2"
head="$3"

paths_file="$policy/paths"
fingerprints_file="$policy/owner-fingerprints"
signers_file="$policy/allowed_signers"

if [ ! -s "$fingerprints_file" ] || [ ! -s "$signers_file" ]; then
  echo "::warning::the base branch names no enforcement key yet ($fingerprints_file, $signers_file): signatures are not checked until the owner adds them"
  exit 0
fi

mapfile -t prefixes < <(grep -v '^[[:space:]]*$' "$paths_file")
mapfile -t allowed < <(grep -v '^[[:space:]]*$' "$fingerprints_file" | tr -d ' ')
for fingerprint in "${allowed[@]}"; do
  if ! [[ "$fingerprint" =~ ^SHA256:[A-Za-z0-9+/]{43}$ ]]; then
    echo "::error::$fingerprints_file holds '$fingerprint', which is no SSH key fingerprint (SHA256:…)"
    exit 1
  fi
done

empty_gnupg="$(mktemp -d)"
trap 'rm -rf "$empty_gnupg"' EXIT
export GNUPGHOME="$empty_gnupg"

touches_enforcement() {
  local commit="$1" file prefix
  while IFS= read -r file; do
    for prefix in "${prefixes[@]}"; do
      case "$file" in
        "$prefix"*) return 0 ;;
      esac
    done
  done < <(git diff-tree --root -m --first-parent --no-commit-id --name-only -r "$commit")
  return 1
}

signed_by_owner() {
  local commit="$1" verdict key_type key fingerprint
  if ! verdict="$(git -c gpg.ssh.allowedSignersFile="$signers_file" verify-commit --raw "$commit" 2>&1)"; then
    return 1
  fi
  read -r key_type key < <(printf '%s\n' "$verdict" |
    sed -nE 's/^Good "git" signature for .+ with ([A-Z0-9-]+) key (SHA256:[A-Za-z0-9+\/]+)$/\1 \2/p' | head -n 1) || return 1
  case "$key_type" in
    *-SK) ;;
    *) return 1 ;;
  esac
  for fingerprint in "${allowed[@]}"; do
    [ "$key" = "$fingerprint" ] && return 0
  done
  return 1
}

failures=0
for commit in $(git rev-list --reverse "$base..$head"); do
  if touches_enforcement "$commit"; then
    if signed_by_owner "$commit"; then
      echo "ok   $commit changes enforcement code and carries the owner's enforcement signature"
    else
      echo "::error::$commit changes enforcement code without the owner's enforcement signature, a hardware-backed SSH key listed in $fingerprints_file (rewrite/enforcement.md §8.3)"
      failures=$((failures + 1))
    fi
  fi
done

[ "$failures" -eq 0 ]
