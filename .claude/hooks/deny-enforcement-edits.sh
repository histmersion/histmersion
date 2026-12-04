#!/usr/bin/env bash
set -u
input=$(cat)
tool=$(printf '%s' "$input" | jq -r '.tool_name // empty' 2>/dev/null)
cwd=$(printf '%s' "$input" | jq -r '.cwd // empty' 2>/dev/null)

deny() {
  jq -n --arg reason "$1" '{hookSpecificOutput: {hookEventName: "PreToolUse", permissionDecision: "deny", permissionDecisionReason: $reason}}'
  exit 0
}

root=$(git -C "${cwd:-.}" rev-parse --show-toplevel 2>/dev/null || true)
paths_file="$root/.github/enforcement/paths"

case "$tool" in
  Edit|Write|NotebookEdit|MultiEdit)
    file=$(printf '%s' "$input" | jq -r '.tool_input.file_path // .tool_input.notebook_path // empty')
    [ -n "$file" ] && [ -n "$root" ] && [ -f "$paths_file" ] || exit 0
    case "$file" in /*) ;; *) file="$cwd/$file" ;; esac
    relative="${file#"$root"/}"
    while IFS= read -r prefix; do
      [ -n "$prefix" ] || continue
      case "$relative" in
        "$prefix"*) deny "$relative is enforcement code (rewrite/enforcement.md §8): only the owner changes it, with the enforcement key. Stop and propose the rule change in the milestone's issue." ;;
      esac
    done < "$paths_file"
    ;;
  Bash)
    command=$(printf '%s' "$input" | jq -r '.tool_input.command // empty')
    flat=$(printf '%s' "$command" | tr '\n' ' ')
    if printf '%s' "$flat" | grep -qE -- '--no-verify|--no-gpg-sign|commit\.gpgsign=false'; then
      deny "skipping hooks or signatures is not allowed (rewrite/enforcement.md §8)"
    fi
    if printf '%s' "$flat" | grep -qE 'git[[:space:]].*push[[:space:]].*(--force([^-]|$)|-f([[:space:]]|$)|\+(next|master))' ||
       printf '%s' "$flat" | grep -qE 'git[[:space:]].*push[[:space:]].*--force-with-lease=(next|master)([:[:space:]]|$)'; then
      deny "force-pushing next or master is not allowed; force-push only your own lane branch with --force-with-lease=<branch>:<sha>"
    fi
    if [ -n "$root" ] && [ -f "$paths_file" ]; then
      while IFS= read -r prefix; do
        [ -n "$prefix" ] || continue
        if printf '%s' "$flat" | grep -qE "(>|tee |mv |cp |rm |sed -i|perl -pi)[^|;&]*${prefix//./\\.}"; then
          deny "$prefix is enforcement code (rewrite/enforcement.md §8): only the owner changes it"
        fi
      done < "$paths_file"
    fi
    ;;
esac
exit 0
