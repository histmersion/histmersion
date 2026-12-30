#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
fixtures="$root/scripts/enforcement/tests/cached-failure"
export SUCCESSFUL_RESULTS_CACHE="$root/project/enforcement/SuccessfulResultsCache.scala"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

build="$work/build"
mkdir -p "$build/project" "$build/src/main/scala"
cp "$fixtures/build.sbt" "$build/build.sbt"
cp "$fixtures/project/RemoteStandIn.scala" "$fixtures/project/plugins.sbt" "$root/project/build.properties" "$build/project/"
export SCALA_VERSION
SCALA_VERSION="$(sed -n 's/^ *val scala = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"
export CACHE_ROOT="$work/cache"

failures=0
log="$work/sbt.log"

source_is() {
  cp "$fixtures/sources/$1.scala" "$build/src/main/scala/Greeting.scala"
}

compile() {
  (cd "$build" && CACHE_FAILURES="$1" sbt -mem 1024 --server -batch compile) > "$log" 2>&1
}

failed_entries() {
  local directory="$CACHE_ROOT/$1/ac"
  if [ -d "$directory" ]; then
    grep -l '"exitCode":1' "$directory"/* 2>/dev/null | wc -l | tr -d ' '
  else
    echo 0
  fi
}

expect() {
  local label="$1" outcome="$2" replayed="$3" compiled="$4"
  local got_outcome=failed got_replayed=no got_compiled=no
  [ "$code" -eq 0 ] && got_outcome=succeeded
  grep -q "cached-failure" "$log" && got_replayed=yes
  grep -qi "compiling 1 Scala source" "$log" && got_compiled=yes
  if [ "$got_outcome/$got_replayed/$got_compiled" = "$outcome/$replayed/$compiled" ]; then
    echo "ok   $label"
  else
    echo "FAIL $label: wanted $outcome, replayed $replayed, compiled $compiled; got $got_outcome, $got_replayed, $got_compiled"
    tail -30 "$log"
    failures=$((failures + 1))
  fi
}

expect_entries() {
  local label="$1" local_want="$2" remote_want="$3"
  local local_got remote_got
  local_got="$(failed_entries local)"
  remote_got="$(failed_entries remote)"
  if [ "$local_got/$remote_got" = "$local_want/$remote_want" ]; then
    echo "ok   $label"
  else
    echo "FAIL $label: wanted $local_want local and $remote_want remote failures stored, got $local_got and $remote_got"
    failures=$((failures + 1))
  fi
}

source_is Broken
compile true
code=$?
expect "sbt alone: the broken source fails by compiling" failed no yes
expect_entries "sbt alone stores the failure locally and remotely" 1 1
compile true
code=$?
expect "sbt alone: the same inputs replay the cached failure without compiling" failed yes no

rm -rf "$CACHE_ROOT/local"
compile false
code=$?
expect "the build: a failure the remote cache holds is compiled again" failed no yes
expect_entries "the build stores no failure locally and adds none remotely" 0 1
compile false
code=$?
expect "the build: the same inputs compile again" failed no yes

source_is Fixed
compile false
code=$?
expect "the build: the fixed source compiles" succeeded no yes
rm -rf "$build/target"
compile false
code=$?
expect "the build: a success is still served from the cache" succeeded no no

if [ "$failures" -ne 0 ]; then
  exit 1
fi
