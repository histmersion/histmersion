#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
umask 022

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
fail() { echo "stage-jvm: $*" >&2; exit 1; }
usage() { echo "usage: bash scripts/bundle/stage-jvm.sh <stage-name> [kit-dir] [cli-command-file] [maven-dir]" >&2; exit 2; }
[ "$#" -ge 1 ] && [ "$#" -le 4 ] || usage
name="$1"
case "$name" in
  ""|.*|*[!a-zA-Z0-9._-]*) usage ;;
esac
kit="${2:-$root/target/kit}"
command_file="${3:-$root/target/native/histmersion.command}"
maven="${4:-$root/target/bundle/plugin-repository/maven}"
[ -f "$kit/kit.json" ] && [ -f "$kit/classpath" ] || fail "no relink kit at $kit (sbt server/relinkKit with SLOTH_JAR)"
[ -f "$command_file" ] || fail "no CLI command file at $command_file (sbt cli/nativeImageCommand writes it without linking)"
classpath="$(awk 'previous == "-cp" {print; exit} {previous = $0}' "$command_file")"
main_class="$(tail -1 "$command_file")"
[ -n "$classpath" ] || fail "$command_file names no class path"
case "$main_class" in com.histmersion.*) ;; *) fail "$command_file names no Histmersion main class" ;; esac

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
mkdir -p "$dest/bin" "$dest/libexec" "$dest/cli-jvm/lib"
cp -R "$kit" "$dest/kit"
index=0
: > "$dest/cli-jvm/classpath"
IFS=: read -r -a jars <<< "$classpath"
for jar in "${jars[@]}"; do
  [ -f "$jar" ] || fail "the CLI class path names a missing jar: $jar"
  index=$((index + 1))
  target="$(printf '%03d-%s' "$index" "$(basename "$jar")")"
  install -m 0644 "$jar" "$dest/cli-jvm/lib/$target"
  printf '%s\n' "$target" >> "$dest/cli-jvm/classpath"
done
printf '%s\n' "$main_class" > "$dest/cli-jvm/main-class"
install -m 0755 "$root/scripts/bundle/cli-jvm.sh" "$dest/bin/histmersion"
install -m 0755 "$root/scripts/bundle/server-jvm.sh" "$dest/bin/histmersion-server"
for script in relink server-jvm signing toolchain; do
  install -m 0755 "$root/scripts/bundle/$script.sh" "$dest/bin/histmersion-$script"
done
install -m 0755 "$root/scripts/bundle/server-verified.sh" "$dest/libexec/histmersion-server-verified"
install -m 0755 "$root/scripts/bundle/codesign-identity-macos.sh" "$dest/libexec/codesign-identity-macos.sh"
install -m 0644 "$root/scripts/bundle/kit-common.sh" "$root/scripts/bundle/graalvm-pins.txt" "$dest/libexec/"
install -m 0644 "$root/LICENSE" "$root/NOTICE" "$dest/"
if [ -d "$maven" ]; then cp -R "$maven" "$dest/maven"; fi
printf '%s\n' "$dest"
