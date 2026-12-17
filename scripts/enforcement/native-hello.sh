#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
hello="hello from the capture-checked native"

for name in "$@"; do
  command_file="$root/target/native/$name.command"
  if [ ! -f "$command_file" ]; then
    echo "[M-NATIVE] $name: no command at $command_file; run sbt $name/nativeImageCommand first" >&2
    exit 1
  fi
  mapfile -t command < "$command_file"
  if ! "${command[@]}"; then
    echo "[M-NATIVE] native-image failed for $name" >&2
    exit 1
  fi
  binary="$root/target/native/$name"
  said="$("$binary" --self-check)"
  if [[ "$said" != *"$hello"* ]]; then
    echo "[M-NATIVE] $name ran but did not say hello:" >&2
    echo "$said" >&2
    exit 1
  fi
  echo "[M-NATIVE] $name said: $said"
done
