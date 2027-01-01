#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
fixtures="$root/scripts/enforcement/tests/timeout-thread-dump"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

build="$work/build"
mkdir -p "$build/project" "$build/src/test/scala"
cp "$fixtures/build.sbt" "$build/build.sbt"
cp "$fixtures"/sources/*.scala "$build/src/test/scala/"
cp "$root/project/build.properties" "$build/project/"
echo "Compile / unmanagedSources += file(\"$root/project/enforcement/TimeoutThreadDump.scala\")" > "$build/project/plugins.sbt"
export SCALA_VERSION MUNIT_VERSION
SCALA_VERSION="$(sed -n 's/^ *val scala = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"
MUNIT_VERSION="$(sed -n 's/^ *val munit = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"

failures=0
coloured_log="$work/sbt-coloured.log"
log="$work/sbt.log"
escape=$'\033'

run_sbt() {
  (cd "$build" && sbt -mem 1024 --server -batch "$1") > "$coloured_log" 2>&1
  code=$?
  sed "s/${escape}\[[0-9;?]*[A-Za-z]//g" "$coloured_log" > "$log"
}

expect() {
  local label="$1"
  shift
  if "$@"; then
    echo "ok   $label"
  else
    echo "FAIL $label"
    failures=$((failures + 1))
  fi
}

run_sbt timeoutLaws
grep '^ok   timeout\|^FAIL timeout' "$log"
expect "the laws of the timeout detection hold" test "$code" -eq 0

run_sbt test
expect "the timed-out test fails the run" test "$code" -ne 0
expect "munit reports the timeout" grep -q "test timed out after 2 seconds" "$log"
expect "a thread dump of the forked test JVM follows the timeout" grep -q "thread dump of forked test JVM" "$log"
expect "the dump shows where the test waits" grep -q "WaitingSuite\$.parkedOn" "$log"
expect "the other tests of the suite still run" grep -q "1 failed.*0 ignored, 3 total" "$log"
expect "only the timed-out test is dumped" test "$(grep -c "thread dump of forked test JVM" "$log")" -eq 1

if [ "$failures" -ne 0 ]; then
  tail -60 "$log"
  exit 1
fi
