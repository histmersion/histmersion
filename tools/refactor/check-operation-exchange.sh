#!/usr/bin/env bash
set -euo pipefail

root="$(git rev-parse --show-toplevel)"
fixture="$root/tools/refactor/operation-exchange-fixture"
temporary="$(mktemp -d)"
trap 'rm -rf "$temporary"' EXIT
mkdir -p "$temporary/actual"
export OPERATION_EXCHANGE_RULE_JAR="$temporary/operation-exchange.jar"
scala-cli --power package --server=false --library "$root/tools/refactor/OperationExchange.scala" \
  -o "$OPERATION_EXCHANGE_RULE_JAR"
scalafix() {
  scala-cli run --server=false -q -S 2.13.18 \
    --dep ch.epfl.scala:scalafix-cli_2.13.18:0.14.9 \
    --dep org.scala-lang:scala3-library_3:3.7.4 \
    --main-class scalafix.cli.Cli -- --tool-classpath "$OPERATION_EXCHANGE_RULE_JAR" "$@"
}
export -f scalafix
"$root/.claude/skills/scalafix/scripts/run-rule.sh" class:OperationExchange "$fixture/input"
for source in Fixture.scala Samples.scala Unrelated.scala project.scala; do
  cp "$fixture/input/$source" "$temporary/actual/$source"
done

scala-cli compile --server=false "$temporary/actual" --semanticdb --semanticdb-targetroot "$temporary/semanticdb"
scalafix --rules class:OperationExchange \
  --scala-version 3.10.2 --sourceroot "$temporary/actual" \
  "$temporary/actual/Fixture.scala" "$temporary/actual/Samples.scala" \
  "$temporary/actual/Unrelated.scala" "$temporary/actual/project.scala"
scalafmt --config "$root/.scalafmt.conf" --mode any --non-interactive "$temporary/actual"
for source in Fixture.scala Samples.scala Unrelated.scala project.scala; do
  diff -u "$fixture/expected/$source" "$temporary/actual/$source"
done
scala-cli compile --server=false "$fixture/expected"
scala-cli compile --server=false "$temporary/actual"
printf '%s\n' 'ok: formatted rewrite matches the expected sources and both compile'
