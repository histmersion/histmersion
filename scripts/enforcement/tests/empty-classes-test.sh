#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
fixtures="$root/scripts/enforcement/tests/empty-classes"
scrub="$root/scripts/dev/cache_scrub.py"
export SUCCESSFUL_RESULTS_CACHE="$root/project/enforcement/SuccessfulResultsCache.scala"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

build="$work/build"
mkdir -p "$build/project" "$build/src/main/scala"
cp "$fixtures/build.sbt" "$build/build.sbt"
cp "$root/scripts/enforcement/tests/cached-failure/project/RemoteStandIn.scala" \
  "$root/scripts/enforcement/tests/cached-failure/project/plugins.sbt" "$root/project/build.properties" "$build/project/"
export SCALA_VERSION
SCALA_VERSION="$(sed -n 's/^ *val scala = "\(.*\)"$/\1/p' "$root/project/enforcement/Versions.scala")"
export CACHE_ROOT="$work/cache"

failures=0
log="$work/sbt.log"

compile() {
  rm -rf "$build/target"
  (cd "$build" && GUARDED="$1" sbt -mem 1024 --server -batch compile) > "$log" 2>&1
  code=$?
}

empty_results() {
  local cache="$CACHE_ROOT/$1"
  if [ -d "$cache/ac" ]; then
    python3 "$scrub" --dry-run "$cache" | sed -n 's/^would delete \([0-9]*\) result(s).*/\1/p'
  else
    echo 0
  fi
}

classes() {
  find "$build/target" -name 'Greeting.class' -path '*/classes/*' 2>/dev/null | wc -l | tr -d ' '
}

check() {
  local label="$1" wanted="$2" got="$3"
  if [ "$got" = "$wanted" ]; then
    echo "ok   $label"
  else
    echo "FAIL $label: wanted $wanted, got $got"
    tail -30 "$log"
    failures=$((failures + 1))
  fi
}

compiled() {
  if grep -qi "compiling 1 Scala source" "$log"; then echo yes; else echo no; fi
}

(cd "$build" && sbt -mem 1024 --server -batch predicateLaws) > "$log" 2>&1
code=$?
grep '^ok   predicate\|^FAIL predicate' "$log"
check "the laws of the empty packed directory predicates hold" 0 "$code"

compile false
check "sbt alone: a build with no sources compiles" 0 "$code"
check "sbt alone stores the empty classes directory locally" 1 "$(empty_results local)"
check "sbt alone stores the empty classes directory remotely" 1 "$(empty_results remote)"
python3 "$scrub" "$CACHE_ROOT/local" > /dev/null
python3 "$scrub" "$CACHE_ROOT/remote" > /dev/null
check "the scrub deletes the local result restoring an empty directory" 0 "$(empty_results local)"
check "the scrub deletes the remote result restoring an empty directory" 0 "$(empty_results remote)"

compile true
check "the build: a build with no sources compiles" 0 "$code"
check "the build stores no empty classes directory locally" 0 "$(empty_results local)"
check "the build stores no empty classes directory remotely" 0 "$(empty_results remote)"

cp "$fixtures/sources/Greeting.scala" "$build/src/main/scala/Greeting.scala"
compile true
check "the build: the source compiles" "0/yes" "$code/$(compiled)"
check "the build: its classes are written" 1 "$(classes)"
compile true
check "the build: a non-empty result is still served from the cache" "0/no/1" "$code/$(compiled)/$(classes)"

rm -rf "$CACHE_ROOT/remote"
check "the repro poisons the stored compile result" 1 "$(python3 "$fixtures/poison.py" "$CACHE_ROOT/local")"
compile false
check "sbt alone: the poisoned result is served and leaves no classes" "0/no/0" "$code/$(compiled)/$(classes)"
compile true
check "the build: the poisoned result is refused and the source compiles again" "0/yes/1" "$code/$(compiled)/$(classes)"

if [ "$failures" -ne 0 ]; then
  exit 1
fi
