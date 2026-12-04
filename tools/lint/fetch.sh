#!/usr/bin/env bash
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
props=target/build-versions.properties
version() { grep "^$1=" "$props" | cut -d= -f2; }
seconds=${HISTMERSION_LINT_FETCH_SECONDS:-150}
attempts=${HISTMERSION_LINT_FETCH_ATTEMPTS:-3}
bounded() {
  local attempt
  for attempt in $(seq 1 "$attempts"); do
    if timeout "$seconds" "$@"; then return 0; fi
    echo "fetch: attempt $attempt of $attempts did not finish in ${seconds}s: $*" >&2
  done
  return 1
}
scalafix="ch.epfl.scala:scalafix-cli_$(version scalafixScala):$(version scalafix)"
munit="org.scalameta::munit:$(version munit)"
bounded scala-cli compile --server=false -q --test -S "$(version scala)" --dep "$scalafix" --dep "$munit" tools/lint/rules
bounded scala-cli compile --server=false -q --test -S "$(version scala)" --dep "$munit" tools/lint/count
work=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$work"' EXIT
grep -rhE '^//> using (scala|dep) ' tools/refactor/guideline-fixture/expected | sort -u > "$work/Fetch.scala"
echo 'object Fetch' >> "$work/Fetch.scala"
bounded scala-cli compile --server=false -q "$work"
echo "fetch: the lint tools' dependencies are in the cache"
