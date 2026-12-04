#!/usr/bin/env bash
set -u
input=$(cat)
tool=$(printf '%s' "$input" | jq -r '.tool_name // empty' 2>/dev/null)
cwd=$(printf '%s' "$input" | jq -r '.cwd // empty' 2>/dev/null)

guarded=(
  .github/enforcement/ruleset-master.json
  .github/enforcement/owner-fingerprints
  .github/enforcement/allowed_signers
  .claude/hooks/
  .claude/settings.json
)

deny() {
  jq -n --arg reason "$1" '{hookSpecificOutput: {hookEventName: "PreToolUse", permissionDecision: "deny", permissionDecisionReason: $reason}}'
  exit 0
}

owner_only() {
  printf '%s is the owner'"'"'s: it takes effect only on master, or it guards the agents themselves (rewrite/enforcement.md §8). Stop and propose the change to the owner.' "$1"
}

existing_directory() {
  local directory="$1"
  while [ -n "$directory" ] && [ ! -d "$directory" ]; do
    directory=$(dirname "$directory")
  done
  printf '%s' "$directory"
}

case "$tool" in
  Edit|Write|NotebookEdit|MultiEdit)
    file=$(printf '%s' "$input" | jq -r '.tool_input.file_path // .tool_input.notebook_path // empty')
    [ -n "$file" ] || exit 0
    case "$file" in /*) ;; *) file="${cwd:-$PWD}/$file" ;; esac
    root=$(git -C "$(existing_directory "$(dirname "$file")")" rev-parse --show-toplevel 2>/dev/null || true)
    [ -n "$root" ] || exit 0
    relative="${file#"$root"/}"
    for prefix in "${guarded[@]}"; do
      case "$relative" in
        "$prefix"*) deny "$(owner_only "$relative")" ;;
      esac
    done
    ;;
  Bash|Monitor)
    command=$(printf '%s' "$input" | jq -r '.tool_input.command // empty')
    flat=$(printf '%s' "$command" | tr '\n' ' ')
    if printf '%s' "$flat" | grep -qE -- '--no-verify|--no-gpg-sign|commit\.gpgsign=false'; then
      deny "skipping hooks or signatures is not allowed (rewrite/enforcement.md §8)"
    fi
    if printf '%s' "$flat" | grep -qE 'git[[:space:]].*push[[:space:]].*(--force([^-]|$)|-f([[:space:]]|$)|\+(next|master))' ||
       printf '%s' "$flat" | grep -qE 'git[[:space:]].*push[[:space:]].*--force-with-lease=(next|master)([:[:space:]]|$)'; then
      deny "force-pushing next or master is not allowed; force-push only your own lane branch with --force-with-lease=<branch>:<sha>"
    fi
    for prefix in "${guarded[@]}"; do
      pattern="${prefix%/}"
      if printf '%s' "$flat" | grep -qE "(>|tee |mv |cp |rm |ln |sed -i|perl -pi)[^|;&]*${pattern//./\\.}"; then
        deny "$(owner_only "$prefix")"
      fi
    done
    ;;
esac
exit 0
