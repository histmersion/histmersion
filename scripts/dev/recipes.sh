#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd -P)"
cd "$root"
recipe="${1:?a recipe is required}"
shift
case "$recipe" in
  list) exec just --list --unsorted ;;
  bundle) exec bash scripts/bundle/stage-native.sh "$@" ;;
  test-db) exec bash scripts/dev/test-db.sh up ;;
  test-db-down) exec bash scripts/dev/test-db.sh down ;;
  test-it|test-quick) exec python3 scripts/dev/test_run.py "$recipe" "$@" ;;
  test-scripts) exec python3 -m unittest discover -s scripts/dev/tests -p 'test_tooling*.py' -v ;;
  licences) exec python3 scripts/dev/licences.py "$@" ;;
  fmt) exec scalafmt --non-interactive ;;
  fmt-check) exec bash scripts/enforcement/format-check.sh ;;
  docs-venv|docs-build|docs-serve) exec bash scripts/dev/docs.sh "${recipe#docs-}" ;;
  cli-docs|api-docs)
    producer="$root/scripts/docs/references.sh"
    if [ ! -f "$producer" ]; then
      echo "M11 S8 must provide scripts/docs/references.sh (cli|api [--check]) before $recipe can run" >&2
      exit 1
    fi
    exec bash "$producer" "${recipe%-docs}" "$@"
    ;;
  mcp-json) exec python3 scripts/dev/mcp_json.py "$@" ;;
  plugin) exec sbt --client "server/Test/runMain com.histmersion.server.generatePlugin $root" ;;
  *) echo "unknown recipe: $recipe" >&2; exit 2 ;;
esac
