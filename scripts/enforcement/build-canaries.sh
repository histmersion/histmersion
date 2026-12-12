#!/usr/bin/env bash
set -uo pipefail

root="$(cd "${1:-$(dirname "$0")/../..}" && pwd)"
canaries="$root/modules/enforcement-canaries/canaries/builds"
logs="$root/target/build-canaries"
mkdir -p "$logs"

failures=0
for directory in "$canaries"/*/; do
  id="$(basename "$directory")"
  command="$(tr -d '\n' < "$directory/command")"
  log="$logs/$id.log"
  (cd "$root" && sbt "-Dhistmersion.canary=$id" --server -batch "$command") > "$log" 2>&1
  code=$?
  if [ "$code" -eq 0 ]; then
    echo "FAIL $id: '$command' succeeded with the canary on; the rule is off (log: $log)"
    failures=$((failures + 1))
  elif ! grep -qF "[$id]" "$log"; then
    echo "FAIL $id: '$command' failed without [$id] (log: $log)"
    failures=$((failures + 1))
  else
    missing=0
    if [ -f "$directory/required" ]; then
      while IFS= read -r required; do
        if [ -n "$required" ] && ! grep -qF "$required" "$log"; then
          echo "FAIL $id: missing required diagnostic '$required' (log: $log)"
          missing=1
        fi
      done < "$directory/required"
    fi
    if [ "$missing" -eq 0 ]; then
      echo "ok   builds/$id"
    else
      failures=$((failures + 1))
    fi
  fi
done

if [ "$failures" -ne 0 ]; then
  exit 1
fi
