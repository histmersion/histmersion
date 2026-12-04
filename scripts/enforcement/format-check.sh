#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
logs="$root/target/format-check"
mkdir -p "$logs"

check() {
  local log="$1"
  shift
  scalafmt --check --non-interactive "$@" > "$log" 2>&1
  local code=$?
  if [ "$code" -ne 0 ] || grep -qE 'ParseError|PositionException|error:' "$log"; then
    return 1
  fi
  return 0
}

canary="$(mktemp -d)"
printf 'package com.histmersion.canary\n\nfinal class Unparseable:\n  def run(f: Int ->{this} Int): Int = f(1)\n' > "$canary/Unparseable.scala"
if check "$logs/canary.log" --config "$root/.scalafmt.conf" "$canary/Unparseable.scala"; then
  echo "FAIL E-FORMAT: an unparseable source passed the format check; the check is off (log: $logs/canary.log)"
  exit 1
fi
echo "ok   E-FORMAT canary: an unparseable source fails the check"

cd "$root" || exit 1
if ! check "$logs/check.log"; then
  cat "$logs/check.log"
  echo "[E-FORMAT] a tracked source is not formatted, or scalafmt cannot parse it (rewrite/enforcement.md §5.7)"
  exit 1
fi
echo "ok   every tracked source is formatted and parseable"
