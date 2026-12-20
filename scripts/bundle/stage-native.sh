#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
umask 022

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
fail() { echo "stage-native: $*" >&2; exit 1; }
usage() { echo "usage: bash scripts/bundle/stage-native.sh <stage-name> [native-dir]" >&2; exit 2; }
[ "$#" -ge 1 ] && [ "$#" -le 2 ] || usage
name="$1"
case "$name" in
  ""|.*|*[!a-zA-Z0-9._-]*) usage ;;
esac
native="${2:-$root/target/native}"
for binary in histmersion histmersion-server; do
  [ -f "$native/$binary" ] && [ -s "$native/$binary" ] && [ -x "$native/$binary" ] && [ ! -L "$native/$binary" ] \
    || fail "missing regular executable: $native/$binary (use CI's native artifacts)"
done

for directory in target target/bundle; do
  [ ! -L "$root/$directory" ] || fail "staging directory is a symlink: $directory"
  mkdir -p "$root/$directory"
done
dest="$root/target/bundle/$name"
[ ! -e "$dest" ] && [ ! -L "$dest" ] || fail "destination already exists: $dest"
mkdir "$dest"
cleanup() {
  if [ "$?" -ne 0 ]; then rm -rf "$dest"; fi
}
trap cleanup EXIT
mkdir "$dest/bin" "$dest/libexec"
for binary in histmersion histmersion-server; do
  install -m 0755 "$native/$binary" "$dest/bin/$binary"
done
for script in relink server-jvm signing toolchain; do
  install -m 0755 "$root/scripts/bundle/$script.sh" "$dest/bin/histmersion-$script"
done
install -m 0755 "$root/scripts/bundle/server-verified.sh" "$dest/libexec/histmersion-server-verified"
install -m 0755 "$root/scripts/bundle/codesign-identity-macos.sh" "$dest/libexec/codesign-identity-macos.sh"
install -m 0644 "$root/scripts/bundle/kit-common.sh" "$root/scripts/bundle/graalvm-pins.txt" "$dest/libexec/"
install -m 0644 "$root/LICENSE" "$root/NOTICE" "$dest/"

seeds="$dest/.seeds"
git -C "$root" ls-files -z -- db/places db/periods db/gazetteer > "$seeds"
while IFS= read -r -d '' path; do
  case "$path" in
    *.py|*.sh|*/__pycache__/*|*/testdata/*) continue ;;
  esac
  [ -f "$root/$path" ] && [ ! -L "$root/$path" ] || fail "missing regular seed asset: $path"
  mkdir -p "$dest/$(dirname "$path")"
  install -m 0644 "$root/$path" "$dest/$path"
done < "$seeds"
rm "$seeds"
for asset in db/places/01-natural-earth.json db/periods/periodo-seed.json db/gazetteer/extracts.json; do
  [ -s "$dest/$asset" ] || fail "missing seed asset: $asset"
done
printf '%s\n' "$dest"
