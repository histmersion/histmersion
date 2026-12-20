#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"
mode=--write
case "${1:-}" in
  --check) mode=--check ;;
  "") ;;
  *) echo "usage: bash tools/gen-reference-docs.sh [--check]" >&2; exit 1 ;;
esac
if [ "$#" -gt 1 ]; then
  echo "usage: bash tools/gen-reference-docs.sh [--check]" >&2
  exit 1
fi
sbt --client "server/Test/runMain com.histmersion.server.generateReferencePages \"$root\" $mode"
