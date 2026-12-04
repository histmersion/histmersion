#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
hook="$root/.claude/hooks/deny-enforcement-edits.sh"
cases="$root/.claude/hooks/deny-enforcement-edits.cases.jsonl"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
repo="$work/repo"
git init -q "$repo"
repo="$(cd "$repo" && pwd -P)"

failures=0
while IFS= read -r line; do
  [ -n "$line" ] || continue
  input="$(printf '%s' "$line" | jq -c --arg repo "$repo" 'walk(if type == "string" then gsub("REPO"; $repo) else . end)')"
  want="$(printf '%s' "$input" | jq -r '.want')"
  decision="$(printf '%s' "$input" | bash "$hook" | jq -r '.hookSpecificOutput.permissionDecision // empty')"
  got="${decision:-allow}"
  label="$(printf '%s' "$input" | jq -r '.tool_name + " " + (.tool_input.file_path // .tool_input.command)')"
  if [ "$got" = "$want" ]; then
    echo "ok   $want $label"
  else
    echo "FAIL $label: wanted $want, got $got"
    failures=$((failures + 1))
  fi
done < "$cases"

[ "$failures" -eq 0 ]
