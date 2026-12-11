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
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- --check "$fixture/input/Sample.scala" "$fixture/input/Shadowed.scala" "$fixture/input/SingleClause.scala" "$fixture/input/Plain.scala"
rejected=$?
set -e
if [ "$rejected" -ne 1 ]; then
  printf '%s\n' 'FAIL: the audit did not reject the nonconforming input'
  exit 1
fi
cp -R "$fixture/input" "$temporary/actual"
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- "$temporary/actual/Sample.scala" "$temporary/actual/Shadowed.scala" "$temporary/actual/SingleClause.scala" "$temporary/actual/Plain.scala"
diff -u "$fixture/expected/Sample.scala" "$temporary/actual/Sample.scala"
diff -u "$fixture/expected/Shadowed.scala" "$temporary/actual/Shadowed.scala"
diff -u "$fixture/expected/SingleClause.scala" "$temporary/actual/SingleClause.scala"
diff -u "$fixture/expected/Plain.scala" "$temporary/actual/Plain.scala"
scalafmt --config "$root/.scalafmt.conf" --mode any --non-interactive "$temporary/actual"
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- --check "$temporary/actual/Sample.scala" "$temporary/actual/Shadowed.scala" "$temporary/actual/SingleClause.scala" "$temporary/actual/Plain.scala"
scala-cli compile --server=false "$temporary/actual"
scala-cli compile --server=false "$fixture/input/project.scala" "$fixture/input/RootKernel.scala" "$fixture/input/SampleKernel.scala" "$root/tools/refactor/import-conventions-conflict/Shadowed.scala"
cp "$root/tools/refactor/import-conventions-conflict/Shadowed.scala" "$temporary/conflict.scala"
set +e
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- --check "$temporary/conflict.scala"
refused_check=$?
scala-cli run --server=false "$root/tools/refactor/ImportConventions.scala" --main-class ImportConventions -- "$temporary/conflict.scala"
refused_rewrite=$?
set -e
if [ "$refused_check" -ne 1 ] || [ "$refused_rewrite" -ne 1 ]; then
  printf '%s\n' 'FAIL: a shadowed package was accepted'
  exit 1
fi
cmp "$root/tools/refactor/import-conventions-conflict/Shadowed.scala" "$temporary/conflict.scala"
