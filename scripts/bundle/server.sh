#!/usr/bin/env bash
set -euo pipefail
echo "server.sh is retired: native images are built only in CI." >&2
echo "Use assemble.py <stage-name> --inputs <CI-artifact-directory> --pg <runtime> --converter <runtime>." >&2
exit 2
