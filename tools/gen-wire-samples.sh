#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"
if [ "$#" -gt 0 ]; then
  echo "usage: [HISTMERSION_UPDATE_WIRE_SAMPLES=1] bash tools/gen-wire-samples.sh" >&2
  exit 1
fi
mode=--check
if [ "${HISTMERSION_UPDATE_WIRE_SAMPLES:-}" = "1" ]; then
  mode=--write
fi
sbt --server -batch "server/Test/runMain com.histmersion.server.generateWireSamples \"$root\" $mode"
