#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=install-common.sh
. "$here/install-common.sh"
install_bundle macos "$@"
