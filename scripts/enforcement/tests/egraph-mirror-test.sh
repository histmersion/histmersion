#!/usr/bin/env bash
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
fixtures="$root/scripts/enforcement/tests/egraph-mirror"
work="$(mktemp -d)"
inside="$root/maven-central-mirror.sbt"
trap 'rm -rf "$work"; rm -f "$inside"' EXIT

failures=0
check() {
  local label="$1" want="$2" config="$3"
  local log="$work/check.log"
  (cd "$root" && SBT_CONFIG_HOME="$config" sbt --server -batch projects) > "$log" 2>&1
  local code=$?
  local refused=0
  grep -qF "[E-GRAPH]" "$log" && refused=1
  if [ "$want" = "loads" ] && [ "$code" -eq 0 ] && [ "$refused" -eq 0 ]; then
    echo "ok   $label: the build loads"
  elif [ "$want" = "refused" ] && [ "$code" -ne 0 ] && [ "$refused" -eq 1 ]; then
    echo "ok   $label: E-GRAPH refuses it"
  else
    echo "FAIL $label: wanted $want, sbt exited $code"
    tail -20 "$log"
    failures=$((failures + 1))
  fi
}

mkdir -p "$work/admitted/2" "$work/extra/2" "$work/renamed/2" "$work/empty/2"
cp "$fixtures/resolvers.sbt" "$work/admitted/2/maven-central-mirror.sbt"
cp "$fixtures/extra.sbt" "$work/extra/2/maven-central-mirror.sbt"
cp "$fixtures/resolvers.sbt" "$work/renamed/2/mirror.sbt"

check "the action's global mirror file" loads "$work/admitted"
check "another setting in that global file" refused "$work/extra"
check "the resolvers in a global file of another name" refused "$work/renamed"
cp "$fixtures/resolvers.sbt" "$inside"
check "the mirror file inside the checkout" refused "$work/empty"
rm -f "$inside"

if [ "$failures" -ne 0 ]; then
  exit 1
fi
