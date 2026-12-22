#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd -P)"
exec python3 "$root/scripts/bundle/runtimes.py" converter "${1:?usage: $0 <fresh-target-runtime-dir>}"
