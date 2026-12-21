#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
exec python3 "$root/scripts/dev/test_db.py" "$@"
