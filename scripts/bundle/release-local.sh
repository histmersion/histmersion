#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
umask 022

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
usage() {
  cat >&2 <<'EOF'
usage: bash scripts/bundle/release-local.sh <ref> [--jvm-only] [--pg <runtime>] [--converter <runtime>]
                                                  [--prove-runtimes] [--smoke] [--lock <dir>]
Builds this commit's macOS arm64 releases on the owner's Mac (ADR 0123): the native release (both images built and
self-checked here) and the JVM release beside it, each validated, archived with its SHA-256, and SHA256SUMS over
both in target/release/<ref>/. Needs HISTMERSION_NATIVE_HOST=owner-mac, JAVA_HOME at the pinned GraalVM, SLOTH_JAR
at the pinned Sloth assembly and a clean checkout.
  --jvm-only         the JVM release alone: no native image is built
  --pg, --converter  runtimes already built for this commit's locks (scripts/bundle/postgres.sh, converter.sh)
  --prove-runtimes   run the runtimes' own proofs (PostgreSQL binds 55473: only with the test cluster stopped)
  --smoke            smoke each release beside the live install (smoke.sh, the test cluster on 55473)
  --lock <dir>       hold this lock directory (pid inside) for the run, the one the native queue takes
EOF
  exit 2
}
fail() { echo "release-local: $*" >&2; exit 1; }

[ "$#" -ge 1 ] || usage
ref="$1"; shift
case "$ref" in ""|.*|-*|*[!A-Za-z0-9._-]*) usage ;; esac
native=1 pg="" converter="" prove="" smoke="" lock=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --jvm-only) native="" ;;
    --pg) pg="${2:?--pg needs a directory}"; shift ;;
    --converter) converter="${2:?--converter needs a directory}"; shift ;;
    --prove-runtimes) prove=1 ;;
    --smoke) smoke=1 ;;
    --lock) lock="${2:?--lock needs a directory}"; shift ;;
    *) usage ;;
  esac
  shift
done

[ "$(uname -s)-$(uname -m)" = Darwin-arm64 ] || fail "the release is built on the owner's Mac (macOS arm64)"
[ "${HISTMERSION_NATIVE_HOST:-}" = owner-mac ] || fail "set HISTMERSION_NATIVE_HOST=owner-mac (only the owner's Mac builds releases)"
[ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ] || fail "JAVA_HOME must name the pinned GraalVM"
pinned="$(awk '!/^#/ && NF {print $1; exit}' "$root/scripts/bundle/graalvm-pins.txt")"
grep -qx "JAVA_VERSION=\"$pinned\"" "$JAVA_HOME/release" || fail "JAVA_HOME is not GraalVM $pinned (graalvm-pins.txt)"
[ -f "${SLOTH_JAR:-}" ] || fail "SLOTH_JAR must name the pinned Sloth assembly"
[ -z "$(git -C "$root" status --porcelain)" ] || fail "the checkout is not clean; a release is built from a commit"

out="$root/target/release/$ref"
[ ! -e "$out" ] || fail "$out already exists"
platform=macos-arm64
names=("histmersion-$ref-$platform-jvm")
[ -z "$native" ] || names=("histmersion-$ref-$platform" "${names[@]}")
for name in "${names[@]}"; do
  [ ! -e "$root/target/bundle/$name" ] && [ ! -e "$root/target/bundle/$name.tar.gz" ] || fail "target/bundle/$name exists"
done
mkdir -p "$out/logs"

if [ -n "$lock" ]; then
  mkdir "$lock" 2>/dev/null || fail "the lock $lock is held (pid $(cat "$lock/pid" 2>/dev/null || echo '?'))"
  echo $$ > "$lock/pid"
  trap 'rm -rf "$lock"' EXIT
fi

head="$(git -C "$root" rev-parse HEAD)"
began=$SECONDS
step() {
  local name="$1" log; shift
  log="$out/logs/$name.log"
  echo "→ $name"
  local start=$SECONDS rc=0
  (cd "$root" && "$@") > "$log" 2>&1 || rc=$?
  echo "  exit $rc in $((SECONDS - start)) s ($log)"
  [ "$rc" = 0 ] || fail "$name failed; its log: $log"
}

export SLOTH_JAR HISTMERSION_NATIVE_HOST
export HISTMERSION_NATIVE_HEAD="$head"
unset HISTMERSION_NATIVE_PROOF GITHUB_ACTIONS
nat="$root/target/native"
step producers sbt --server -batch "server/relinkKit; server/pluginRepo; cli/nativeImageCommand; server/nativeImageCommand"
step resolver-classpath sbt --server -batch "export plugin-resolver/Runtime/fullClasspathAsJars"
step web-classpath sbt --server -batch "export web/Compile/fullClasspath"

if [ -n "$native" ]; then
  rm -rf "$nat/traces"
  step metadata python3 scripts/bundle/native.py check
  for image in histmersion histmersion-server; do
    step "sloth-$image" python3 scripts/bundle/native.py prepare --command "$nat/$image.command" --sloth "$SLOTH_JAR"
  done
  step trace-cli python3 scripts/bundle/native.py trace --command "$nat/histmersion.prepared.command" --output "$nat/traces/cli"
  step trace-server python3 scripts/bundle/native.py trace --command "$nat/histmersion-server.prepared.command" --output "$nat/traces/server"
  step metadata-cli python3 scripts/bundle/native.py prepare --command "$nat/histmersion.command" --sloth "$SLOTH_JAR" --metadata "$nat/traces/cli"
  step metadata-server python3 scripts/bundle/native.py prepare --command "$nat/histmersion-server.command" --sloth "$SLOTH_JAR" --metadata "$nat/traces/server"
  step image-cli python3 scripts/bundle/native.py build --command "$nat/histmersion.prepared.command"
  step image-server python3 scripts/bundle/native.py build --command "$nat/histmersion-server.prepared.command"
fi

if [ -z "$pg" ]; then pg="$out/pg"; step postgres bash scripts/bundle/postgres.sh "$pg"; fi
if [ -z "$converter" ]; then converter="$out/converter"; step converter bash scripts/bundle/converter.sh "$converter"; fi
if [ -n "$prove" ]; then
  step prove-postgres python3 scripts/bundle/runtimes.py prove-postgres "$pg"
  step prove-converter python3 scripts/bundle/runtimes.py prove-converter "$converter"
fi

step licences python3 scripts/bundle/dependencies.py --server-command "$nat/histmersion-server.command" \
  --cli-command "$nat/histmersion.command" --resolver-export "$out/logs/resolver-classpath.log" \
  --web-export "$out/logs/web-classpath.log" --sloth-version "sha256:$(shasum -a 256 "$SLOTH_JAR" | awk '{print $1}')" \
  --out "$out/licences.json"
collected=(python3 scripts/bundle/assemble.py collect "$out/inputs" --kit target/kit
  --maven target/bundle/plugin-repository/maven --cli-command "$nat/histmersion.command"
  --licences "$out/licences.json" --java-home "$JAVA_HOME" --origin owner-mac)
[ -z "$native" ] || collected+=(--native "$nat")
step collect "${collected[@]}"

for name in "${names[@]}"; do
  case "$name" in *-jvm) variant=jvm ;; *) variant=native ;; esac
  step "assemble-$variant" python3 scripts/bundle/assemble.py assemble "$name" --variant "$variant" \
    --inputs "$out/inputs" --pg "$pg" --converter "$converter"
  if [ -n "$smoke" ]; then
    step "smoke-$variant" bash scripts/bundle/smoke.sh "target/bundle/$name" --mode "$variant"
  fi
  mv "$root/target/bundle/$name.tar.gz" "$root/target/bundle/$name.tar.gz.sha256" "$out/"
done
(cd "$out" && shasum -a 256 -- *.tar.gz > SHA256SUMS && shasum -a 256 -c --quiet SHA256SUMS)
echo "released ${head:0:10} in $(((SECONDS - began) / 60)) min: $out"
cat "$out/SHA256SUMS"
