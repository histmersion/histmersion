#!/usr/bin/env bash
set -uo pipefail
. "$(dirname "$0")/lib.sh"

apply=0
if [ "${1:-}" = "--apply" ]; then apply=1; shift; fi

rule=$(rule_spec "$1")
project=$(cd "$2" && pwd)
expected=${3:+$(cd "$3" && pwd)}

prepare_project "$project"

echo "== Running ${rule#file:}"
run_scalafix "$rule" 2>&1 | tee "$work/.scalafix.log"
scalafix_status=${PIPESTATUS[0]}
status=0
case $scalafix_status in
  0) ;;
  64) echo "note: scalafix exited with 64 because lints with Error severity were reported" ;;
  *) echo "FAIL: scalafix failed with exit code $scalafix_status (see the messages above: unknown rule, rule doesn't compile, ...)"; status=1 ;;
esac

echo "== Checking lints"
check_lints "$work/.scalafix.log" || status=1

echo "== Changes made by the rule"
(cd "$work" && for f in $sources; do diff -u "$project/$f" "$f" --label "a/$f" --label "b/$f"; done)

if [ -n "$expected" ]; then
  echo "== Comparing with $expected"
  mismatch=0
  for f in $sources; do
    if [ ! -f "$expected/$f" ]; then
      echo "missing in expected: $f"
      mismatch=1
    elif ! diff -u "$expected/$f" "$work/$f" --label "expected/$f" --label "actual/$f"; then
      mismatch=1
    fi
  done
  if [ $mismatch -eq 0 ]; then echo "OK: the result matches the expected output"; else echo "FAIL: the result differs from the expected output"; status=1; fi
fi

echo "== Compiling the rewritten sources"
rm -rf "$work/.scala-build" "$work/.semanticdb"
if scala-cli compile "$work" >"$work/.compile.log" 2>&1; then
  echo "OK: the rewritten sources compile"
else
  cat "$work/.compile.log"
  echo "FAIL: the rewritten sources don't compile"
  status=1
fi

if [ $apply -eq 1 ]; then
  if [ $status -eq 0 ]; then
    for f in $sources; do
      cmp -s "$work/$f" "$project/$f" || { cp "$work/$f" "$project/$f" && echo "applied: $f"; }
    done
  else
    echo "not applied: fix the failures above first"
  fi
fi
exit $status
