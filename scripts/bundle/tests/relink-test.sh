#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/.."

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export HOME="$tmp/home" SDKMAN_DIR="$tmp/no-sdkman"
unset JAVA_HOME GRAALVM_HOME HISTMERSION_CONFIG 2>/dev/null || true
mkdir -p "$HOME"
state="$tmp/state"; fakes="$tmp/fakes"; mkdir -p "$state" "$fakes"
export STATE="$state"

passed=0; failed=0
ok()   { passed=$((passed + 1)); echo "  ok   $1"; }
bad()  { failed=$((failed + 1)); echo "  FAIL $1"; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

graal="$tmp/graalvm"; mkdir -p "$graal/bin"
echo 'JAVA_VERSION="25.0.5.0.3"' > "$graal/release"
cat > "$graal/bin/java" <<'SH'
#!/bin/bash
echo "java $*" >> "$STATE/java.calls"
args=" $* "
inventory() {
  local state="$1"
  printf 'plugin\thello\t0.1.0\t24\t%s\t%s\n' "$state" "$([ "$state" = registered ] || echo "UnknownSetting(hello,api-key)")"
  printf 'jar\thello\thello-0.1.0.jar\n'
  printf 'grant\thello\thosts\texample.org\n'
  [ -f "$STATE/jvm-plugins-unapproved" ] && printf 'approval\thello\t%s\n' "$(printf 'ab%.0s' $(seq 32))"
  printf 'provides\thello\tsource-fetcher\thello\n'
  printf 'bundled\t30\n'
  printf 'spi\t24\n'
}
case "$args" in
  *"pluginResolver resolve "*)
    set -- "$@"; while [ "$1" != --lib ]; do shift; done; lib="$2"
    cat "$STATE/resolve.out" 2>/dev/null
    rc="$(cat "$STATE/resolve.rc" 2>/dev/null || echo 0)"
    if [ "$rc" = 0 ] && [ "${args#* --check }" = "$args" ]; then
      mkdir -p "$lib"; : > "$lib/classpath"
      if [ -f "$STATE/resolve.dep" ]; then n="$(cat "$STATE/resolve.dep")"; echo dep > "$lib/$n"; echo "$n" > "$lib/classpath"; fi
    fi
    exit "$rc" ;;
  *" --plugins "*)
    for a; do out="$a"; done
    [ -f "$STATE/jvm-unloadable" ] && { echo "Exception: cannot load"; exit 1; }
    if [ -f "$STATE/jvm-plugins-fail" ]; then inventory failed > "$out"; else inventory registered > "$out"; fi
    echo "plugin inventory: 5 lines" ;;
  *" --self-check "*) echo "hello from the capture-checked native server" ;;
  *" -jar "*sloth.jar*) exit 0 ;;
  *SlothVerify.java*) exit 0 ;;
  *) echo "fake java: unexpected $*" >&2; exit 9 ;;
esac
SH
cat > "$graal/bin/native-image" <<'SH'
#!/bin/bash
echo "native-image $*" >> "$STATE/ni.calls"
while [ $# -gt 0 ]; do [ "$1" = -o ] && out="$2"; shift; done
[ -f "$STATE/ni.fail" ] && { echo "Error: fake link failure"; exit 1; }
status=registered; [ -f "$STATE/ni-plugins-fail" ] && status=failed
selfcheck=0; [ -f "$STATE/ni-selfcheck-fail" ] && selfcheck=1
{ echo '#!/bin/sh'
  echo "# linked"
  [ -f "$STATE/ni-broken" ] && echo "# WILL-NOT-START"
  echo 'if [ "$1" = --self-check ]; then'
  echo "  echo 'hello from the capture-checked native server'; exit $selfcheck"
  echo 'fi'
  echo 'if [ "$1" = --plugins ]; then'
  echo "  printf 'plugin\thello\t0.1.0\t24\t$status\t\nbundled\t30\nspi\t24\n' > \"\$2\"; exit 0"
  echo 'fi'
} > "$out"
chmod +x "$out"
echo "Peak RSS: 1,23GB"
SH
chmod +x "$graal/bin/java" "$graal/bin/native-image"
jdk_only="$tmp/jdk-only"; mkdir -p "$jdk_only/bin"; cp "$graal/release" "$jdk_only/"; cp "$graal/bin/java" "$jdk_only/bin/"

cat > "$fakes/launchctl" <<'SH'
#!/bin/bash
echo "launchctl $*" >> "$STATE/restarts"
bin="$INSTALL/bin/histmersion-server"
if grep -q WILL-NOT-START "$bin" 2>/dev/null; then echo down > "$STATE/up"; else echo up > "$STATE/up"; fi
SH
cp "$fakes/launchctl" "$fakes/systemctl"
cat > "$fakes/curl" <<'SH'
#!/bin/bash
for a; do url="$a"; done
case "$url" in
  */api/health) [ "$(cat "$STATE/up" 2>/dev/null)" = up ] ;;
  *) exit 6 ;;
esac
SH
printf '#!/bin/sh\necho /usr/bin/clang\n' > "$fakes/xcrun"
printf '#!/bin/sh\necho /usr/bin/cc\n' > "$fakes/cc"
printf '#!/bin/sh\necho "codesign $*" >> "$STATE/codesign.calls"\n' > "$fakes/codesign"
printf '#!/bin/sh\necho "security $*" >> "$STATE/security.calls"\nexit 1\n' > "$fakes/security"
cat > "$fakes/gpg" <<'SH'
#!/bin/bash
args=" $* "
sum() { shasum -a 256 "$1" | awk '{print $1}'; }
case "$args" in
  *--list-secret-keys*) echo "fpr:::::::::FAKEKEY:" ;;
  *--detach-sign*) set -- "$@"; while [ "$1" != --output ]; do shift; done; out="$2"; for a; do f="$a"; done
                   echo "sig:$(sum "$f")" > "$out" ;;
  *--verify*) set -- "$@"; while [ "$1" != --verify ]; do shift; done
              if [ "$(cat "$2")" = "sig:$(sum "$3")" ]; then echo "[GNUPG:] VALIDSIG FAKEKEY x"; else echo "[GNUPG:] BADSIG FAKEKEY"; exit 1; fi ;;
esac
SH
chmod +x "$fakes"/*
export PATH="$fakes:$PATH" HISTMERSION_GPG="$fakes/gpg"

seal_kit() {
  (cd "$INSTALL/kit" && find . -type f ! -name SHA256SUMS | sed 's|^\./||' | LC_ALL=C sort \
    | while read -r f; do printf '%s  %s\n' "$(shasum -a 256 "$f" | awk '{print $1}')" "$f"; done > SHA256SUMS)
}
new_install() {
  rm -rf "$tmp/install" "$tmp/data" "$state" && mkdir -p "$state"
  export INSTALL="$tmp/install"
  mkdir -p "$INSTALL/bin" "$INSTALL/libexec" "$INSTALL/kit/lib" "$INSTALL/kit/tools/resolver"
  install -m 0755 "$src/relink.sh" "$INSTALL/bin/histmersion-relink"
  install -m 0755 "$src/signing.sh" "$INSTALL/bin/histmersion-signing"
  install -m 0755 "$src/server-jvm.sh" "$INSTALL/bin/histmersion-server-jvm"
  install -m 0644 "$src/kit-common.sh" "$INSTALL/libexec/kit-common.sh"
  install -m 0755 "$src/server-verified.sh" "$INSTALL/libexec/histmersion-server-verified"
  printf '#!/bin/sh\n# stock\necho old\n' > "$INSTALL/bin/histmersion-server"; chmod +x "$INSTALL/bin/histmersion-server"
  echo '{"digest":"e3b0","spiVersion":24,"jars":[],"mode":"native"}' > "$INSTALL/bin/histmersion-server.plugin-set.json"
  echo "kit jar" > "$INSTALL/kit/lib/a.jar"
  echo a.jar > "$INSTALL/kit/classpath"
  echo "--no-fallback" > "$INSTALL/kit/native-image.args"
  echo com.histmersion.server.histmersionServer > "$INSTALL/kit/main-class"
  echo 25.0.5.0.3 > "$INSTALL/kit/graalvm-version"
  echo "org.scala-lang:scala3-library_3:3.10.2" > "$INSTALL/kit/modules"
  : > "$INSTALL/kit/excludes"
  echo sloth > "$INSTALL/kit/tools/sloth.jar"; echo verify > "$INSTALL/kit/tools/SlothVerify.java"
  echo resolver > "$INSTALL/kit/tools/resolver/histmersion-plugin-resolver.jar"
  echo histmersion-plugin-resolver.jar > "$INSTALL/kit/tools/resolver/classpath"
  echo '{"format":1,"version":"0.1.0","graalvm":"25.0.5.0.3","spiVersion":1}' > "$INSTALL/kit/kit.json"
  seal_kit
  export HISTMERSION_DATA_DIR="$tmp/data"
  mkdir -p "$HISTMERSION_DATA_DIR/plugins"
  echo "plugin" > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
  echo up > "$state/up"
}
export HISTMERSION_GRAALVM_HOME="$graal" HISTMERSION_SERVICE=launchd HISTMERSION_SERVICE_LABEL=test.histmersion.relink \
       HISTMERSION_RELINK_MEMORY_BYTES=$((48 * 1073741824)) HISTMERSION_RELINK_HEALTH_SECONDS=2 \
       HISTMERSION_CODESIGN_IDENTITY=- HISTMERSION_SERVER_URL=http://127.0.0.1:1 HISTMERSION_MACHINE_ID=relink-test
relink() { local rc=0; "$INSTALL/bin/histmersion-relink" "$@" > "$tmp/out" 2>&1 || rc=$?; echo "$rc"; }
binary_has() { grep -q "$1" "$INSTALL/bin/histmersion-server"; }
# shellcheck source=../kit-common.sh
. "$src/kit-common.sh"

echo "relink"

new_install
rc="$(relink)"
check "a relink succeeds (exit 0)" '[ "$rc" = 0 ] || { cat "$tmp/out"; false; }'
check "the new binary is in bin/, the old one is .prev" 'binary_has "# linked" && grep -q "# stock" "$INSTALL/bin/histmersion-server.prev"'
check "the plugin-set record names this directory's digest, SPI and jar; the old one is kept" \
  'grep -q "\"digest\":\"$(hk_plugins_fingerprint "$HISTMERSION_DATA_DIR/plugins")\"" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q "\"spiVersion\":24" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q "\"file\":\"hello-0.1.0.jar\"" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q e3b0 "$INSTALL/bin/histmersion-server.plugin-set.json.prev"'
check "the plugin-set record names what each jar provides, the dependencies, the kit and the link time" \
  'grep -q "\"file\":\"hello-0.1.0.jar\",\"sha256\":\"$(hk_sha256 "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar")\",\"plugins\":\[\"hello\"\]" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q "\"dependencies\":\[\]" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q "\"kit\":\"0.1.0\"" "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -Eq "\"linkedAt\":\"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:]{8}Z\"" "$INSTALL/bin/histmersion-server.plugin-set.json" && python3 -c "import json,sys; json.load(open(sys.argv[1]))" "$INSTALL/bin/histmersion-server.plugin-set.json"'
check "native-image got the kit's arguments, its class path and the Sloth-patched plugin, the output and the main class" \
  'grep -q "@$INSTALL/kit/native-image.args -cp $INSTALL/kit/lib/a.jar:$INSTALL/.relink/plugins/hello-0.1.0.jar -o $INSTALL/.relink/histmersion-server.new com.histmersion.server.histmersionServer" "$state/ni.calls"'
check "Sloth ran over the plugin jar only, then its verifier" 'grep -q "sloth.jar $INSTALL/.relink/plugins/hello-0.1.0.jar" "$state/java.calls" && grep -q SlothVerify.java "$state/java.calls"'
check "the pre-flight inventory ran on the JVM with the plugin on the class path, before the build" \
  'grep -- "--plugins" "$state/java.calls" | grep -q -- "-cp $INSTALL/kit/lib/a.jar:$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar com.histmersion.server.histmersionServer --plugins $INSTALL/.relink/jvm-plugins.tsv"'
check "the pre-flight lists what registered" 'grep -q "hello 0.1.0 (SPI 24) — registered" "$tmp/out"'
check "the service was restarted once" '[ "$(grep -c kickstart "$state/restarts")" = 1 ] && grep -q "test.histmersion.relink" "$state/restarts"'
if [ "$(uname -s)" = Darwin ]; then
  check "signed ad hoc, the keychain never asked (identity -)" 'grep -q "codesign --force --sign - --identifier com.histmersion.server" "$state/codesign.calls" && [ ! -e "$state/security.calls" ]'
else
  check "not code-signed on Linux, the keychain never asked" '[ ! -e "$state/codesign.calls" ] && [ ! -e "$state/security.calls" ] && grep -q "code signing: none on Linux" "$tmp/out"'
fi
check "the work dir and the lock are gone; a log was written" '[ ! -e "$INSTALL/.relink" ] && [ ! -e "$HISTMERSION_DATA_DIR/plugins/.relink.lock" ] && grep -q native-image "$HISTMERSION_DATA_DIR/logs/relink.log"'
check "it reports the build and the peak memory" 'grep -q "Peak RSS: 1,23GB" "$tmp/out"'
rec="$INSTALL/bin/histmersion-server.build"
check "the build record: native, this kit, these plugin jars, this machine, a relink" \
  '[ "$(hk_record_value "$rec" mode)" = native ] && [ "$(hk_record_value "$rec" kit)" = "$(hk_kit_fingerprint "$INSTALL/kit")" ] && [ "$(hk_record_value "$rec" plugins)" = "$(hk_plugins_fingerprint "$HISTMERSION_DATA_DIR/plugins")" ] && [ "$(hk_record_value "$rec" machine)" = "$(hk_machine_id)" ] && [ "$(hk_record_value "$rec" origin)" = relink ]'
check "the record says the binary is current; another plugin jar makes it stale" \
  'hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null && ! hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$tmp/no-plugins" >/dev/null'
rc="$(relink --status)"
check "--status: current after the relink" '[ "$rc" = 0 ] && grep -q "^state: current$" "$tmp/out" && grep -q "hello-0.1.0.jar" "$tmp/out" && grep -q "^signing: off$" "$tmp/out"'
echo "another" > "$HISTMERSION_DATA_DIR/plugins/other-1.0.jar"
rc="$(relink --status)"
check "--status: a jar added since: rebuild needed" '[ "$rc" = 0 ] && grep -q "^state: rebuild needed (linked with other plugins" "$tmp/out"'
rm "$HISTMERSION_DATA_DIR/plugins/other-1.0.jar"

rc="$(relink --rollback)"
check "rollback: the previous binary back, the replaced one kept as .prev" '[ "$rc" = 0 ] && binary_has "# stock" && grep -q "# linked" "$INSTALL/bin/histmersion-server.prev"'
check "rollback: the records follow" 'grep -q e3b0 "$INSTALL/bin/histmersion-server.plugin-set.json" && grep -q hello-0.1.0.jar "$INSTALL/bin/histmersion-server.plugin-set.json.prev"'
check "rollback: the build record goes with its binary (the stock one had none)" '[ ! -e "$rec" ] && [ -f "$rec.prev" ]'
rc="$(relink --status)"
check "--status: the stock binary has no record; with plugins a rebuild is needed" '[ "$rc" = 0 ] && grep -q "no build record" "$tmp/out" && grep -q "^state: rebuild needed" "$tmp/out"'

new_install
rc="$(relink --check)"
check "--check: the pre-flight alone, nothing built or swapped" '[ "$rc" = 0 ] && [ ! -e "$state/ni.calls" ] && binary_has "# stock" && [ ! -e "$state/restarts" ] && grep -q "pre-flight passed" "$tmp/out"'

new_install
touch "$state/jvm-plugins-fail"
rc="$(relink)"
check "a plugin that does not register on the JVM: exit 2 before the build, its problem shown" \
  '[ "$rc" = 2 ] && [ ! -e "$state/ni.calls" ] && binary_has "# stock" && grep -q "hello 0.1.0 — failed: UnknownSetting(hello,api-key)" "$tmp/out"'

new_install
touch "$state/jvm-unloadable"
rc="$(relink)"
check "the server cannot load the plugins on the JVM: exit 2, nothing built" '[ "$rc" = 2 ] && [ ! -e "$state/ni.calls" ] && grep -q "cannot load" "$tmp/out"'

new_install
touch "$state/ni.fail"
rc="$(relink)"
check "native-image fails: exit 3, binary unchanged, no restart, JVM mode suggested" \
  '[ "$rc" = 3 ] && binary_has "# stock" && [ ! -e "$state/restarts" ] && grep -q -- "--jvm" "$tmp/out"'

new_install
touch "$state/ni-selfcheck-fail"
rc="$(relink)"
check "the new binary's self-check fails: exit 3, unchanged" '[ "$rc" = 3 ] && binary_has "# stock" && [ ! -e "$INSTALL/bin/histmersion-server.prev" ]'

new_install
touch "$state/ni-plugins-fail"
rc="$(relink)"
check "the new binary does not register what the JVM did (a plugin without its metadata): exit 3, unchanged" \
  '[ "$rc" = 3 ] && binary_has "# stock" && [ ! -e "$INSTALL/bin/histmersion-server.prev" ] && grep -q "reachability metadata" "$tmp/out"'

new_install
touch "$state/ni-broken"
rc="$(relink)"
check "the new binary does not come up: exit 4, the previous one is back and restarted" \
  '[ "$rc" = 4 ] && binary_has "# stock" && [ "$(grep -c kickstart "$state/restarts")" = 2 ] && [ "$(cat "$state/up")" = up ]'

new_install
rc="$(relink --no-restart)"
check "--no-restart: swapped, not restarted" '[ "$rc" = 0 ] && binary_has "# linked" && [ ! -e "$state/restarts" ]'

new_install
rm "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
rc="$(relink --no-restart)"
check "no plugins: no resolver, no Sloth, the kit alone is linked" \
  '[ "$rc" = 0 ] && ! grep -q pluginResolver "$state/java.calls" && ! grep -q sloth.jar "$state/java.calls" && grep -q -- "-cp $INSTALL/kit/lib/a.jar -o " "$state/ni.calls" && grep -q "\"jars\":\[\]" "$INSTALL/bin/histmersion-server.plugin-set.json"'

new_install
mkdir -p "$HISTMERSION_DATA_DIR/plugins/.relink.lock"; echo $$ > "$HISTMERSION_DATA_DIR/plugins/.relink.lock/pid"
rc="$(relink)"
check "another relink holds the lock: exit 2" '[ "$rc" = 2 ] && grep -q "another relink" "$tmp/out"'
echo 999999 > "$HISTMERSION_DATA_DIR/plugins/.relink.lock/pid"
rc="$(relink --check)"
check "a stale lock (dead pid) is taken over" '[ "$rc" = 0 ]'

new_install
rc="$(HISTMERSION_RELINK_MEMORY_BYTES=$((8 * 1073741824)) relink)"
check "8 GB of memory: refused (exit 2), JVM mode suggested" '[ "$rc" = 2 ] && grep -q "histmersion-relink --jvm" "$tmp/out"'
rc="$(HISTMERSION_RELINK_MEMORY_BYTES=$((8 * 1073741824)) relink --ignore-memory)"
check "--ignore-memory builds anyway" '[ "$rc" = 0 ]'

new_install
echo tampered >> "$INSTALL/kit/lib/a.jar"
rc="$(relink)"
check "a kit that does not match SHA256SUMS: refused (exit 2)" '[ "$rc" = 2 ] && grep -q SHA256SUMS "$tmp/out"'
new_install
echo extra > "$INSTALL/kit/lib/extra.jar"
rc="$(relink)"
check "a jar the kit manifest does not list: refused (exit 2)" '[ "$rc" = 2 ] && grep -q "inconsistent" "$tmp/out"'

new_install
rc="$(HISTMERSION_GRAALVM_HOME="" HISTMERSION_JAVA_HOME="$jdk_only" relink)"
check "no GraalVM with native-image: refused (exit 2), toolchain install named" '[ "$rc" = 2 ] && grep -q "histmersion-toolchain install" "$tmp/out"'
rc="$(HISTMERSION_GRAALVM_HOME="" HISTMERSION_JAVA_HOME="$jdk_only" relink --jvm --no-restart)"
check "…while JVM mode needs only the JDK" '[ "$rc" = 0 ] && cmp -s "$INSTALL/bin/histmersion-server" "$INSTALL/bin/histmersion-server-jvm"'
if [ "$(uname -s)" = Darwin ]; then
  new_install
  printf '#!/bin/sh\nexit 1\n' > "$fakes/xcrun"; chmod +x "$fakes/xcrun"
  rc="$(relink)"
  check "no C toolchain (xcrun finds no clang): refused (exit 2)" '[ "$rc" = 2 ] && grep -q "no C toolchain" "$tmp/out"'
fi
printf '#!/bin/sh\necho /usr/bin/clang\n' > "$fakes/xcrun"; printf '#!/bin/sh\necho /usr/bin/cc\n' > "$fakes/cc"

new_install
mkdir -p "$HISTMERSION_DATA_DIR/signing"; echo FAKEKEY > "$HISTMERSION_DATA_DIR/signing/gpg-key"
rc="$(relink)"
check "provenance on, no signed manifest: refused (exit 2)" '[ "$rc" = 2 ] && grep -q "signed manifest" "$tmp/out"'
"$INSTALL/bin/histmersion-signing" sign-plugins > /dev/null
rc="$(relink)"
check "provenance on, the directory signed: relinked, the binary's checksum signed" \
  '[ "$rc" = 0 ] && [ -f "$INSTALL/bin/histmersion-server.sha256.asc" ] && grep -q "histmersion-server$" "$INSTALL/bin/histmersion-server.sha256"'
echo "dropped in" > "$HISTMERSION_DATA_DIR/plugins/sneaky-1.0.jar"
rc="$(relink)"
check "a jar dropped in after signing: refused (exit 2)" '[ "$rc" = 2 ] && grep -q "does not match its signed manifest" "$tmp/out"'
rc="$(relink --status)"
check "--status names the unsigned directory" 'grep -q "does NOT match its signed manifest" "$tmp/out"'
rc="$(relink --unsigned)"
check "--unsigned goes on with a warning" '[ "$rc" = 0 ] && grep -q "going on (--unsigned)" "$tmp/out"'
lrc=0; "$INSTALL/libexec/histmersion-server-verified" --self-check > "$tmp/l.out" 2>&1 || lrc=$?
check "--unsigned does not bypass the service's start-time plugin verification" '[ "$lrc" = 78 ] && grep -q "differs from its signed manifest" "$tmp/l.out"'
"$INSTALL/bin/histmersion-signing" sign-plugins > /dev/null
lrc=0; "$INSTALL/libexec/histmersion-server-verified" > "$tmp/l.out" 2>&1 || lrc=$?
check "the service's launcher verifies the relinked binary and starts it" '[ "$lrc" = 0 ] && grep -q "verified histmersion-server .* signed by FAKEKEY" "$tmp/l.out"'

new_install
mkdir -p "$HISTMERSION_DATA_DIR/signing"; echo FAKEKEY > "$HISTMERSION_DATA_DIR/signing/gpg-key"
"$INSTALL/bin/histmersion-signing" sign-plugins > /dev/null
rc="$(relink --no-restart)"
rc="$(relink --rollback --no-restart)"
check "provenance on, the previous binary never signed (the stock one): rollback refused (exit 2) before anything moved" \
  '[ "$rc" = 2 ] && grep -q "previous binary is not verified" "$tmp/out" && binary_has "# linked"'
"$INSTALL/bin/histmersion-signing" sign-binary > /dev/null
rc="$(relink --rollback --no-restart)"
check "…signed with sign-binary (you vouch for it): rolled back, and the launcher starts it" \
  '[ "$rc" = 0 ] && binary_has "# stock" && "$INSTALL/libexec/histmersion-server-verified" > "$tmp/l.out" 2>&1 && grep -q verified "$tmp/l.out"'

new_install
rc="$(relink --jvm)"
check "--jvm: no build; the launcher becomes bin/histmersion-server, the record says jvm" \
  '[ "$rc" = 0 ] && [ ! -e "$state/ni.calls" ] && cmp -s "$INSTALL/bin/histmersion-server" "$INSTALL/bin/histmersion-server-jvm" && grep -q "\"mode\":\"jvm\"" "$INSTALL/bin/histmersion-server.plugin-set.json"'
check "--jvm: the build record says jvm, so an install never takes it for a native binary" \
  'grep -qx "mode=jvm" "$INSTALL/bin/histmersion-server.build" && ! hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null'
check "--jvm without provenance: no signed checksum" '[ ! -e "$INSTALL/bin/histmersion-server.sha256.asc" ]'
rc="$(relink --status)"
check "--status in JVM mode: current, then a restart is needed after a change" '[ "$rc" = 0 ] && grep -q "^state: current (JVM mode)$" "$tmp/out"'
echo "newer" > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
rc="$(relink --status)"
check "…a changed jar in JVM mode: restart needed" 'grep -q "^state: restart needed" "$tmp/out"'
new_install
mkdir -p "$HISTMERSION_DATA_DIR/signing"; echo FAKEKEY > "$HISTMERSION_DATA_DIR/signing/gpg-key"
"$INSTALL/bin/histmersion-signing" sign-plugins > /dev/null
rc="$(relink --jvm --no-restart)"
check "--jvm with provenance: the launcher put in bin/ has its SHA-256 signed, so the service's verified start accepts it" \
  '[ "$rc" = 0 ] && hk_verify_binary "$INSTALL/bin/histmersion-server" "$INSTALL/bin/histmersion-server.sha256" "$INSTALL/bin/histmersion-server.sha256.asc" FAKEKEY >/dev/null'

new_install
echo "pom" > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.pom"
echo "org.example-xml_3-2.4.0.jar" > "$state/resolve.dep"
echo "resolved 1 plugin dependencies" > "$state/resolve.out"
rc="$(relink)"
lib="$HISTMERSION_DATA_DIR/plugins/lib"
check "deps: the pre-flight resolves the plugins' dependencies into plugins/lib first, with the install's repository" \
  '[ "$rc" = 0 ] && grep -q "pluginResolver resolve --kit $INSTALL/kit --lib $lib --histmersion-repo $INSTALL/maven $HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar" "$state/java.calls" && grep -q "resolved 1 plugin dependencies" "$tmp/out"'
check "deps: the dependency is Sloth-patched and linked beside the plugin" \
  'grep -q "sloth.jar $INSTALL/.relink/plugins/org.example-xml_3-2.4.0.jar" "$state/java.calls" && grep -q -- "-cp $INSTALL/kit/lib/a.jar:$INSTALL/.relink/plugins/hello-0.1.0.jar:$INSTALL/.relink/plugins/org.example-xml_3-2.4.0.jar " "$state/ni.calls"'
check "deps: the JVM inventory has it on the class path" 'grep -- "--plugins" "$state/java.calls" | grep -q "$lib/org.example-xml_3-2.4.0.jar"'
check "deps: the plugin-set record lists it with its SHA-256" \
  'grep -q "\"dependencies\":\[{\"file\":\"org.example-xml_3-2.4.0.jar\",\"sha256\":\"$(hk_sha256 "$lib/org.example-xml_3-2.4.0.jar")\"}\]" "$INSTALL/bin/histmersion-server.plugin-set.json"'
check "deps: the build record changes with a dependency jar of lib/" \
  'hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null && echo other > "$lib/org.example-xml_3-2.4.0.jar" && ! hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null && echo dep > "$lib/org.example-xml_3-2.4.0.jar"'
check "deps: the build record changes with the POM" \
  'hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null && echo changed >> "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.pom" && ! hk_build_current "$INSTALL/bin/histmersion-server" "$INSTALL/kit" "$HISTMERSION_DATA_DIR/plugins" >/dev/null'

new_install
echo "pluginResolver: a plugin requires a newer module version than the kit ships" > "$state/resolve.out"; echo 2 > "$state/resolve.rc"
rc="$(relink)"
check "deps: a plugin that needs a newer version of a shipped library: refused (exit 2), nothing built" \
  '[ "$rc" = 2 ] && [ ! -e "$state/ni.calls" ] && binary_has "# stock" && grep -q "newer module version" "$tmp/out"'

new_install
rc="$(relink --resolve --lib "$tmp/staged-lib" --repo https://repo.example.org/m2 --check "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar")"
check "--resolve passes its options and jars to the resolver, with the install's repository" \
  '[ "$rc" = 0 ] && grep -q "pluginResolver resolve --kit $INSTALL/kit --lib $tmp/staged-lib --histmersion-repo $INSTALL/maven --repo https://repo.example.org/m2 --check $HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar" "$state/java.calls"'
echo 2 > "$state/resolve.rc"
rc="$(relink --resolve)"
check "--resolve without jars: the plugins directory's; the resolver's exit code" \
  '[ "$rc" = 2 ] && grep -q "pluginResolver resolve --kit $INSTALL/kit --lib $HISTMERSION_DATA_DIR/plugins/lib --histmersion-repo $INSTALL/maven $HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar" "$state/java.calls"'
rm "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"; mkdir -p "$HISTMERSION_DATA_DIR/plugins/lib"
rc="$(relink --resolve)"
check "--resolve with no plugin jars left: lib/ removed, nothing resolved" '[ "$rc" = 0 ] && [ ! -e "$HISTMERSION_DATA_DIR/plugins/lib" ]'

new_install
mkdir -p "$tmp/new"; echo "new plugin" > "$tmp/new/oabooks-0.3.0.jar"
echo "org.scala-lang.modules-scala-xml_3-2.4.0.jar" > "$state/resolve.dep"
rc=0; "$INSTALL/bin/histmersion-relink" --describe --repo /m2 "$tmp/new/oabooks-0.3.0.jar" > "$tmp/out" 2> "$tmp/err" || rc=$?
check "--describe: the jar's dependencies resolved apart, its inventory on stdout with its dependency" \
  '[ "$rc" = 0 ] && grep -q "^dependency	org.scala-lang.modules-scala-xml_3-2.4.0.jar$" "$tmp/out" && grep -q "^plugin	hello	0.1.0	24	registered" "$tmp/out" && grep -q "^spi	24$" "$tmp/out" && grep -q -- "--repo /m2 $tmp/new/oabooks-0.3.0.jar" "$state/java.calls"'
check "--describe: the inventory ran with only the kit, the jar and its dependency (not the installed plugins)" \
  'grep -- "--plugins" "$state/java.calls" | tail -1 | grep -q -- "-cp $INSTALL/kit/lib/a.jar:$tmp/new/oabooks-0.3.0.jar:" && ! grep -- "--plugins" "$state/java.calls" | tail -1 | grep -q "hello-0.1.0.jar"'
check "--describe leaves the plugins directory alone" '[ ! -e "$HISTMERSION_DATA_DIR/plugins/lib" ] && [ ! -e "$HISTMERSION_DATA_DIR/plugins/oabooks-0.3.0.jar" ]'
rc="$(relink --describe "$tmp/new/absent.jar")"
check "--describe of a missing jar: exit 4" '[ "$rc" = 4 ]'
echo 2 > "$state/resolve.rc"
rc="$(relink --describe "$tmp/new/oabooks-0.3.0.jar")"
check "--describe when its dependencies are refused: the resolver's exit code" '[ "$rc" = 2 ]'

new_install
echo "org.example-xml_3-2.4.0.jar" > "$state/resolve.dep"
jrc=0; HISTMERSION_JAVA_HOME="$graal" "$INSTALL/bin/histmersion-server-jvm" --self-check > "$tmp/jvm.out" 2>&1 || jrc=$?
check "JVM mode: lib/ not resolved from these jars yet: resolved at start, the dependency on the class path" \
  '[ "$jrc" = 0 ] && [ "$(grep -c "pluginResolver resolve" "$state/java.calls")" = 1 ] && grep -- "--self-check" "$state/java.calls" | grep -q "$HISTMERSION_DATA_DIR/plugins/lib/org.example-xml_3-2.4.0.jar"'
hk_plugin_inputs "$HISTMERSION_DATA_DIR/plugins" > "$HISTMERSION_DATA_DIR/plugins/lib/inputs"
jrc=0; HISTMERSION_JAVA_HOME="$graal" "$INSTALL/bin/histmersion-server-jvm" --self-check > "$tmp/jvm.out" 2>&1 || jrc=$?
check "JVM mode: lib/ current (its inputs are the directory's): not resolved again" '[ "$jrc" = 0 ] && [ "$(grep -c "pluginResolver resolve" "$state/java.calls")" = 1 ]'

new_install
echo "org.example-xml_3-2.4.0.jar" > "$state/resolve.dep"
relink --resolve > /dev/null
: > "$state/java.calls"
touch "$state/jvm-plugins-fail"
rc=0; "$INSTALL/bin/histmersion-relink" --inventory > "$tmp/out" 2> "$tmp/err" || rc=$?
check "--inventory: the installed plugins and their resolved dependencies described on the JVM, failures included" \
  '[ "$rc" = 0 ] && grep -q "^plugin	hello	0.1.0	24	failed" "$tmp/out" && grep -q "^grant	hello	hosts	example.org$" "$tmp/out" && grep -- "--plugins" "$state/java.calls" | grep -q -- "-cp $INSTALL/kit/lib/a.jar:$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar:$HISTMERSION_DATA_DIR/plugins/lib/org.example-xml_3-2.4.0.jar "'
check "--inventory resolves nothing, builds nothing and swaps nothing" \
  '! grep -q pluginResolver "$state/java.calls" && [ ! -e "$state/ni.calls" ] && binary_has "# stock" && [ ! -e "$INSTALL/.relink" ]'
touch "$state/jvm-plugins-unapproved"
rc="$(relink --check)"
check "pre-flight: a plugin awaiting approval is refused with its digest and the command that approves it" \
  '[ "$rc" = 2 ] && grep -q "hello asks for grants awaiting your approval (sha256:abab.*): histmersion plugin approve hello" "$tmp/out"'
rm -f "$state/jvm-plugins-unapproved" "$state/jvm-plugins-fail"
touch "$state/jvm-unloadable"
rc="$(relink --inventory)"
check "--inventory when the plugins cannot be loaded: exit 3" '[ "$rc" = 3 ]'
rm -f "$state/jvm-unloadable"

rc="$(relink --bogus)"
check "an unknown argument: usage (exit 1)" '[ "$rc" = 1 ]'
check "no master plugin tool is called anywhere" '! grep -rq pluginTool "$src/relink.sh" "$src/server-jvm.sh"'

echo "$passed passed, $failed failed"
[ "$failed" -eq 0 ]
