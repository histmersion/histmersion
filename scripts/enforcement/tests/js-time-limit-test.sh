#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
fixtures="$root/scripts/enforcement/tests/js-time-limit"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

build="$work/build"
mkdir -p "$build/project" "$build/src/test/scala"
cp "$fixtures/build.sbt" "$build/build.sbt"
cp "$fixtures"/sources/*.scala "$build/src/test/scala/"
cp "$root/project/build.properties" "$build/project/"
{
  grep '^addSbtPlugin("com.kubuszok" % "sbt-kubuszok"' "$root/project/plugins.sbt"
  echo
  echo "Compile / unmanagedSources += file(\"$root/project/enforcement/JsTestTimeLimit.scala\")"
} > "$build/project/plugins.sbt"
export SCALA_VERSION MUNIT_VERSION
SCALA_VERSION="$(sed -n 's/^ *val scala = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"
MUNIT_VERSION="$(sed -n 's/^ *val munit = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"
export LIMIT_SECONDS=30
outer_seconds=600
timeout_tool="$(command -v timeout || command -v gtimeout)"

failures=0
coloured_log="$work/sbt-coloured.log"
log="$work/sbt.log"
escape=$'\033'

run() {
  local started
  started=$(date +%s)
  (cd "$build" && "$timeout_tool" -k 30 "$outer_seconds" sbt -mem 1024 --server -batch "testOnly $1") > "$coloured_log" 2>&1
  code=$?
  elapsed=$(($(date +%s) - started))
  sed "s/${escape}\[[0-9;?]*[A-Za-z]//g" "$coloured_log" > "$log"
}

expect() {
  local label="$1" outcome="$2" stopped="$3" evidence="$4"
  local got_outcome=failed got_stopped=no got_evidence=no
  [ "$code" -eq 0 ] && got_outcome=succeeded
  [ "$code" -eq 124 ] && got_outcome=hung
  grep -q "did not finish within $LIMIT_SECONDS seconds" "$log" && got_stopped=yes
  grep -q "$evidence" "$log" && got_evidence=yes
  [ "$stopped" = either ] && stopped="$got_stopped"
  if [ "$got_outcome/$got_stopped/$got_evidence" = "$outcome/$stopped/yes" ]; then
    echo "ok   $label (${elapsed}s)"
  else
    echo "FAIL $label: wanted $outcome, stopped $stopped, '$evidence' logged;" \
      "got $got_outcome, $got_stopped, $got_evidence after ${elapsed}s"
    tail -40 "$log"
    failures=$((failures + 1))
  fi
}

run PassingSuite
expect "a passing suite passes within the limit" succeeded no "Test run PassingSuite finished: 0 failed"
run ThrowingSuite
expect "a suite that throws while being constructed fails, naming the suite, at the latest at the limit" \
  failed either "==> X ThrowingSuite"
run NeverSuite
expect "a test that never completes is stopped at the limit and fails" failed yes "Test run NeverSuite started"

if [ "$failures" -ne 0 ]; then
  exit 1
fi
