#!/usr/bin/env bash
set -euo pipefail
here=tools/refactor/error-types-fixture
run_rule=.claude/skills/scalafix/scripts/run-rule.sh
out=/tmp/histmersion-error-types-fixture
rm -rf "$out"
mkdir -p "$out/collect"
cp -R "$here/input/." "$out/collect/"
cp "$here/collect.conf" "$out/collect/.scalafix.conf"
echo "== collect"
bash "$run_rule" tools/refactor/ErrorTypesToProblems.scala "$out/collect" "$out/collect"
echo "== the verdicts"
diff -u "$here/expected-report.tsv" "$out/report.tsv"
echo "OK: the report matches"
echo "== apply"
bash "$run_rule" tools/refactor/ErrorTypesToProblems.scala "$here/input" "$here/expected"
