#!/usr/bin/env bash
set -euo pipefail

base="$1"
target="$2"

while IFS= read -r path; do
  [ -n "$path" ] || continue
  path="${path%/}"
  rm -rf "${target:?}/$path"
  if [ -e "$base/$path" ]; then
    mkdir -p "$(dirname "$target/$path")"
    cp -R "$base/$path" "$target/$path"
  fi
done < "$base/.github/enforcement/paths"

echo "the base branch's enforcement code now governs $target"
