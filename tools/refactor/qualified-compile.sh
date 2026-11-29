#!/usr/bin/env bash
set -uo pipefail
log=$1
shift
mkdir -p "$(dirname "$log")"
timeout "${QUALIFIED_COMPILE_TIMEOUT:-3000}" sbt --server -batch -J-Xss16m -J-Xmx6g \
  "set every scalafmtOnCompile := false" "set every maxErrors := 100000" "$@" >"$log" 2>&1
rc=$?
echo "rc=$rc"
