#!/usr/bin/env bash
set -u
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:?usage: run-canaries.sh <log dir>}"
mkdir -p "$out"
common=(--scala 3.10.1 --dep com.softwaremill.ox::core:1.0.2 -O -Werror -O -Wall -O -source:future)
cc=(-O -language:experimental.captureChecking)
scala-cli --power package --server=false --library "${common[@]}" "${cc[@]}" "$here/caps" -o "$out/caps.jar" -f >"$out/caps.log" 2>&1 \
  || { echo "caps library failed"; exit 1; }
for canary in "$here"/canaries/*.scala; do
  name="$(basename "$canary" .scala)"
  scala-cli compile --server=false "${common[@]}" "${cc[@]}" --jar "$out/caps.jar" "$canary" >"$out/$name.on.log" 2>&1
  on=$?
  scala-cli compile --server=false "${common[@]}" --jar "$out/caps.jar" "$canary" >"$out/$name.off.log" 2>&1
  off=$?
  echo "$name on=$on off=$off"
done
