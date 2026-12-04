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
    echo "ok   builds/$id"
  fi
done

if [ "$failures" -ne 0 ]; then
  exit 1
fi
