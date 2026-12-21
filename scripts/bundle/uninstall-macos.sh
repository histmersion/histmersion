#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=uninstall-common.sh
. "$here/uninstall-common.sh"
uninstall_bundle macos "$@"
