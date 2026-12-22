#!/usr/bin/env bash
set -euo pipefail

master="${1:-da330851a5d4992df26fd5ca69c71e375095d3b4}"
root="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
here="$root/tools/m7/free-text-dates"
output="$root/modules/upstreams/media/src/test/resources/media/free-text-dates.tsv"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

git -C "$root" archive "$master" modules/plugins/media/src/main/scala/com/histmersion/plugins/media/FreeTextDates.scala |
  tar -x -C "$work"
scala-cli run \
  "$work/modules/plugins/media/src/main/scala/com/histmersion/plugins/media/FreeTextDates.scala" \
  "$here/Stubs.scala" "$here/Answers.scala" \
  --scala 3.10.2-RC2 --dependency io.github.iltotore::iron:3.4.1 --server=false \
  --main-class com.histmersion.plugins.media.freeTextDateAnswers -- "$output"
printf 'master %s\nsource %s\nanswers %s\n' "$master" \
  "$(git -C "$root" show "$master:modules/plugins/media/src/main/scala/com/histmersion/plugins/media/FreeTextDates.scala" | shasum -a 256 | cut -d' ' -f1)" \
  "$(shasum -a 256 "$output" | cut -d' ' -f1)"
