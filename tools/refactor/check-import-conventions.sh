#!/usr/bin/env bash
set -euo pipefail

root="$(git rev-parse --show-toplevel)"
fixture="$root/tools/refactor/import-conventions-fixture"
temporary="$(mktemp -d)"
trap 'rm -rf "$temporary"' EXIT
export IMPORT_CONVENTIONS_RULE_JAR="$temporary/import-conventions.jar"
scala-cli --power package --server=false --library "$root/tools/refactor/ImportConventions.scala" -o "$IMPORT_CONVENTIONS_RULE_JAR"
scalafix() {
  scala-cli run --server=false -q -S 2.13.18 \
    --dep ch.epfl.scala:scalafix-cli_2.13.18:0.14.9 \
    --dep org.scala-lang:scala3-library_3:3.7.4 \
    --main-class scalafix.cli.Cli -- --tool-classpath "$IMPORT_CONVENTIONS_RULE_JAR" "$@"
}
export -f scalafix
"$root/.claude/skills/scalafix/scripts/run-rule.sh" class:ImportConventions "$fixture/input" "$fixture/expected"
scala-cli compile --server=false "$fixture/expected"
set +e
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- --check "$fixture/input/Sample.scala" "$fixture/input/Shadowed.scala"
rejected=$?
set -e
if [ "$rejected" -ne 1 ]; then
  printf '%s\n' 'FAIL: the audit did not reject the nonconforming input'
  exit 1
fi
cp -R "$fixture/input" "$temporary/actual"
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- "$temporary/actual/Sample.scala" "$temporary/actual/Shadowed.scala"
diff -u "$fixture/expected/Sample.scala" "$temporary/actual/Sample.scala"
diff -u "$fixture/expected/Shadowed.scala" "$temporary/actual/Shadowed.scala"
scalafmt --config "$root/.scalafmt.conf" --mode any --non-interactive "$temporary/actual"
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- --check "$temporary/actual/Sample.scala" "$temporary/actual/Shadowed.scala"
scala-cli compile --server=false "$temporary/actual"
