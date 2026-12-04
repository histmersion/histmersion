#!/usr/bin/env bash
set -u
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:?usage: run-canaries.sh <log dir>}"
mkdir -p "$out"
fork=3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY
cp="$(cs fetch --classpath "ch.epfl.lara:scala3-compiler_3:$fork" "ch.epfl.lara:stainless-dotty-plugin_$fork:0.11.2" ch.epfl.lara:stainless-library_3:0.11.2)"
for canary in "$here"/canaries/*.scala; do
  name="$(basename "$canary" .scala)"
  start=$(date +%s)
  (cd "$out" && timeout 300 java -cp "$cp" stainless.Main --config-file="$here/canaries/canary.conf" \
    --json="$out/$name.json" "$canary" >"$out/$name.log" 2>&1)
  code=$?
  echo "$name exit=$code secs=$(( $(date +%s) - start ))"
done
