#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd -P)"
cd "$root"
exec sbt --server -batch -Dsbt.global.localcache="$root/target/sbt-cache" "$@"
