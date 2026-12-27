#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/.."

mkdir -p "$src/../../target"
tmp="$(mktemp -d "$src/../../target/kit-scripts.XXXXXX")"
tmp="$(cd "$tmp" && pwd)"
gpg_tmp=""
cleanup() {
  [ -n "${GNUPGHOME:-}" ] && gpgconf --homedir "$GNUPGHOME" --kill all >/dev/null 2>&1 || true
  [ -z "$gpg_tmp" ] || rm -rf "$gpg_tmp"
  rm -rf "$tmp"
}
trap cleanup EXIT
real_home="$HOME"
export HOME="$tmp/home" SDKMAN_DIR="$tmp/no-sdkman"
unset JAVA_HOME GRAALVM_HOME HISTMERSION_GRAALVM_HOME HISTMERSION_JAVA_HOME 2>/dev/null || true
mkdir -p "$HOME"
export HISTMERSION_DATA_DIR="$tmp/data"

passed=0; failed=0; skipped=0
ok()   { passed=$((passed + 1)); echo "  ok   $1"; }
bad()  { failed=$((failed + 1)); echo "  FAIL $1"; }
skip() { skipped=$((skipped + 1)); echo "  skip $1"; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

install="$tmp/install"
mkdir -p "$install/bin" "$install/libexec" "$install/kit/lib" "$install/kit/tools/resolver"
for s in server-jvm:histmersion-server-jvm toolchain:histmersion-toolchain signing:histmersion-signing; do
  install -m 0755 "$src/${s%%:*}.sh" "$install/bin/${s#*:}"
done
install -m 0644 "$src/kit-common.sh" "$install/libexec/kit-common.sh"
echo 25.0.5.0.3 > "$install/kit/graalvm-version"
printf 'b.jar\na.jar\n' > "$install/kit/classpath"
echo com.histmersion.server.histmersionServer > "$install/kit/main-class"
printf '%s\n' '-J-Xmx12g' > "$install/kit/native-image.args"
printf '{}\n' > "$install/kit/kit.json"
touch "$install/kit/modules" "$install/kit/excludes"
touch "$install/kit/lib/a.jar" "$install/kit/lib/b.jar" "$install/kit/tools/sloth.jar" "$install/kit/tools/SlothVerify.java"
touch "$install/kit/tools/resolver/resolver.jar"
echo resolver.jar > "$install/kit/tools/resolver/classpath"
(cd "$install/kit" && find . -type f | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "${f#./}"; done) > "$tmp/sums"
cp "$tmp/sums" "$install/kit/SHA256SUMS"

echo "server-jvm"
jdk="$tmp/jdk"; mkdir -p "$jdk/bin"; echo 'JAVA_VERSION="25.0.2"' > "$jdk/release"
cat > "$jdk/bin/java" <<'SH'
#!/bin/bash
case " $* " in
  *"pluginTool "*) exit 99 ;;
  # the resolver: one dependency, x-dep-1.0.jar, for any plugin set
  *"pluginResolver resolve "*) set -- "$@"; while [ "$1" != --lib ]; do shift; done
                               mkdir -p "$2"; echo dep > "$2/x-dep-1.0.jar"; echo x-dep-1.0.jar > "$2/classpath"
                               echo resolved >> "$OUT.resolver"; exit 0 ;;
esac
{ echo "HOME_ENV=$HISTMERSION_HOME"; echo "RUNTIME=$HISTMERSION_RUNTIME"; printf 'arg=%s\n' "$@"; } > "$OUT"
SH
chmod +x "$jdk/bin/java"
export OUT="$tmp/jvm.out"
HISTMERSION_JAVA_HOME="$jdk" "$install/bin/histmersion-server-jvm" --self-check
check "no plugins: the kit's class path in its order, the main class, the arguments passed on" \
  'grep -qx "arg=$install/kit/lib/b.jar:$install/kit/lib/a.jar" "$OUT" && grep -qx "arg=com.histmersion.server.histmersionServer" "$OUT" && grep -qx "arg=--self-check" "$OUT"'
check "the bundle's runtime is found from HISTMERSION_HOME (the process is java)" \
  'grep -qx "HOME_ENV=$install" "$OUT" && grep -qx "RUNTIME=true" "$OUT"'
mkdir -p "$HISTMERSION_DATA_DIR/plugins"; echo p > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
HISTMERSION_JAVA_HOME="$jdk" HISTMERSION_JVM_OPTS="-Xmx1g" "$install/bin/histmersion-server-jvm"
check "with plugins: plugin jars and dependencies follow the ordered kit; JVM options first" \
  'grep -qx "arg=$install/kit/lib/b.jar:$install/kit/lib/a.jar:$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar:$HISTMERSION_DATA_DIR/plugins/lib/x-dep-1.0.jar" "$OUT" && grep -qx "arg=-Xmx1g" "$OUT"'
check "with plugins and no record of what lib/ was resolved from: resolved before the start" '[ "$(grep -c resolved "$OUT.resolver")" = 1 ]'
check "plugin discovery belongs to next's host, without master's removed pluginTool" '[ ! -e "$HISTMERSION_DATA_DIR/plugins/.jvm/plugin-set.jar" ]'
rc=0; HISTMERSION_JAVA_HOME="$tmp/none" "$install/bin/histmersion-server-jvm" > "$tmp/e.out" 2>&1 || rc=$?
check "no JDK of the pinned major: exit 3, toolchain install named" '[ "$rc" = 3 ] && grep -q "histmersion-toolchain install" "$tmp/e.out"'
mkdir -p "$HISTMERSION_DATA_DIR/signing"; echo SOMEKEY > "$HISTMERSION_DATA_DIR/signing/gpg-key"
rc=0; HISTMERSION_JAVA_HOME="$jdk" HISTMERSION_GPG=false "$install/bin/histmersion-server-jvm" > "$tmp/e.out" 2>&1 || rc=$?
check "provenance on and the directory unverified: the server does not start (exit 3)" '[ "$rc" = 3 ] && grep -q "signed manifest" "$tmp/e.out"'
rm -rf "$HISTMERSION_DATA_DIR/signing" "$HISTMERSION_DATA_DIR/plugins"

if [ "${1:-}" = --jvm-only ]; then
  echo "$passed passed, $failed failed, $skipped skipped"
  [ "$failed" -eq 0 ]
  exit
fi

echo "toolchain"
fake="$tmp/fake-graal/graalvm-community-25.5.5.0.3+1.1"
mkdir -p "$fake/Contents/Home/bin"
echo 'JAVA_VERSION="25.0.5.0.3"' > "$fake/Contents/Home/release"
printf '#!/bin/sh\necho fake\n' > "$fake/Contents/Home/bin/native-image"; cp "$fake/Contents/Home/bin/native-image" "$fake/Contents/Home/bin/java"
chmod +x "$fake/Contents/Home/bin/"*
tar -czf "$tmp/graal.tar.gz" -C "$tmp/fake-graal" "graalvm-community-25.5.5.0.3+1.1"
sum="$(shasum -a 256 "$tmp/graal.tar.gz" | awk '{print $1}')"
export HISTMERSION_TOOLCHAIN_PLATFORM=test-arch
printf '# a comment\n25.0.5.0.3 test-arch %s file://%s\n' "0000000000000000000000000000000000000000000000000000000000000000" "$tmp/graal.tar.gz" > "$tmp/pins-bad"
rc=0; HISTMERSION_GRAALVM_PINS="$tmp/pins-bad" "$install/bin/histmersion-toolchain" install > "$tmp/t.out" 2>&1 || rc=$?
check "a checksum mismatch: refused (exit 2), nothing unpacked, no download left" \
  '[ "$rc" = 2 ] && grep -q "SHA-256 mismatch" "$tmp/t.out" && [ ! -e "$HISTMERSION_DATA_DIR/toolchain/graalvm-ce-25.0.5.0.3" ] && [ -z "$(ls -A "$HISTMERSION_DATA_DIR/toolchain" 2>/dev/null | grep -v "^\.lock$" || true)" ]'
printf '25.0.5.0.3 test-arch %s file://%s\n' "$sum" "$tmp/graal.tar.gz" > "$tmp/pins"
rc=0; HISTMERSION_GRAALVM_PINS="$tmp/pins" "$install/bin/histmersion-toolchain" install > "$tmp/t.out" 2>&1 || rc=$?
check "the pinned archive is unpacked into the data directory" '[ "$rc" = 0 ] && [ -x "$HISTMERSION_DATA_DIR/toolchain/graalvm-ce-25.0.5.0.3/Contents/Home/bin/native-image" ]'
check "the licence is named on the way" 'grep -q "Classpath Exception" "$tmp/t.out"'
check "path: the provisioned home (macOS layout: Contents/Home)" \
  '[ "$("$install/bin/histmersion-toolchain" path)" = "$HISTMERSION_DATA_DIR/toolchain/graalvm-ce-25.0.5.0.3/Contents/Home" ]'
rc=0; HISTMERSION_GRAALVM_PINS="$tmp/pins" "$install/bin/histmersion-toolchain" install > "$tmp/t.out" 2>&1 || rc=$?
check "install again: already provisioned, nothing downloaded" '[ "$rc" = 0 ] && grep -q "already provisioned" "$tmp/t.out"'
printf '25.0.5.0.3 other-arch %s file://%s\n' "$sum" "$tmp/graal.tar.gz" > "$tmp/pins-other"
"$install/bin/histmersion-toolchain" remove > /dev/null
rc=0; HISTMERSION_GRAALVM_PINS="$tmp/pins-other" "$install/bin/histmersion-toolchain" install > "$tmp/t.out" 2>&1 || rc=$?
check "no pin for this platform: refused (exit 2)" '[ "$rc" = 2 ] && grep -q "no pinned GraalVM" "$tmp/t.out"'
rc=0; HISTMERSION_RELINK_MEMORY_BYTES=$((8 * 1073741824)) "$install/bin/histmersion-toolchain" check > "$tmp/t.out" 2>&1 || rc=$?
check "check: no GraalVM and 8 GB → cannot relink (exit 2), JVM mode named" \
  '[ "$rc" = 2 ] && grep -q "GraalVM CE 25.0.5.0.3: MISSING" "$tmp/t.out" && grep -q "LESS than" "$tmp/t.out" && grep -q "JVM mode" "$tmp/t.out"'
pinned="$(awk '!/^#/ && NF {print $1; exit}' "$src/graalvm-pins.txt")"
check "the repo's pins: one version, the three CI platforms, each a 64-hex SHA-256 and an official release URL" \
  '[ -n "$pinned" ] && [ "$(awk "!/^#/ && NF" "$src/graalvm-pins.txt" | grep -cvE "^$pinned [a-z0-9-]+ [0-9a-f]{64} https://github.com/graalvm/graalvm-ce-builds/releases/download/[^ ]+_bin\.tar\.gz$")" = 0 ] \
   && [ "$(grep -cE "^$pinned (macos-aarch64|linux-x64|linux-aarch64) " "$src/graalvm-pins.txt")" = 3 ]'
rc=0; HISTMERSION_HOME="$tmp/no-kit" HISTMERSION_RELINK_MEMORY_BYTES=$((8 * 1073741824)) bash "$src/toolchain.sh" check > "$tmp/t.out" 2>&1 || rc=$?
check "without a kit, the toolchain's version is the pins' (the one pin)" 'grep -q "GraalVM CE $pinned" "$tmp/t.out"'
sdk_java="$(sed -n 's/^java=\(.*\)-graalce$/\1/p' "$src/../../.sdkmanrc" | tr '+' '.')"
check ".sdkmanrc names the pinned GraalVM CE release" \
  '[ -n "$sdk_java" ] && [ "$(grep -cvE "^#|^$|/releases/download/graal-$sdk_java/" "$src/graalvm-pins.txt")" = 0 ]'

echo "signing"
signing="$install/bin/histmersion-signing"
out="$("$signing" status)"
check "status with nothing set up: GPG off" 'echo "$out" | grep -q "GPG provenance: off"'
if [ "$(uname -s)" = Darwin ]; then
  sm="$(printf 'n\n' | "$signing" setup-macos 2>&1)"
  smt="$(printf 'n\n' | "$signing" setup-macos --trust 2>&1)"
  smn_rc=0; smn="$(printf 'n\n' | "$signing" setup-macos --no-trust 2>&1)" || smn_rc=$?
  cin_rc=0; cin="$(bash "$src/codesign-identity-macos.sh" --no-trust "Histmersion Probe" 2>&1)" || cin_rc=$?
  check "setup-macos leaves the identity untrusted by default (and 'n' changes nothing)" \
    'echo "$sm" | grep -q "left untrusted" && echo "$sm" | grep -q "nothing changed"'
  check "setup-macos --trust says it would trust it" 'echo "$smt" | grep -q "trusts it for code signing"'
  check "setup-macos refuses --no-trust as an unknown argument, before asking" \
    '[ "$smn_rc" != 0 ] && echo "$smn" | grep -q "unknown argument" && ! echo "$smn" | grep -q "Go on"'
  check "codesign-identity-macos.sh refuses --no-trust as an unknown argument" \
    '[ "$cin_rc" = 2 ] && echo "$cin" | grep -q "unknown argument"'
fi
if command -v gpg >/dev/null 2>&1; then
  gpg_tmp="$(mktemp -d)"
  export GNUPGHOME="$gpg_tmp/gnupg"; mkdir -m 700 "$GNUPGHOME"
  gpg --batch --pinentry-mode loopback --passphrase '' --quick-generate-key "Histmersion Test <test@localhost>" ed25519 sign 1d >/dev/null 2>&1
  fpr="$(gpg --batch --with-colons --list-secret-keys | awk -F: '/^fpr:/ {print $10; exit}')"
  mkdir -p "$HISTMERSION_DATA_DIR/plugins"; echo one > "$HISTMERSION_DATA_DIR/plugins/a-1.0.jar"
  "$signing" use-gpg "$fpr" > "$tmp/s.out"
  check "use-gpg keeps the fingerprint (nothing secret) and signs the directory" \
    '[ "$(cat "$HISTMERSION_DATA_DIR/signing/gpg-key")" = "$fpr" ] && [ -f "$HISTMERSION_DATA_DIR/plugins/plugins.manifest.asc" ]'
  check "the manifest is the jars' SHA-256s" 'grep -q "  a-1.0.jar$" "$HISTMERSION_DATA_DIR/plugins/plugins.manifest"'
  check "verify-plugins: good" '"$signing" verify-plugins > /dev/null'
  echo two > "$HISTMERSION_DATA_DIR/plugins/b-1.0.jar"
  check "a jar dropped in: verify-plugins fails" '! "$signing" verify-plugins > /dev/null 2>&1'
  "$signing" sign-plugins > /dev/null
  check "re-signed: verify-plugins good again" '"$signing" verify-plugins > /dev/null'
  echo three > "$HISTMERSION_DATA_DIR/plugins/b-1.0.jar"
  check "a jar changed in place: verify-plugins fails" '! "$signing" verify-plugins > /dev/null 2>&1'
  echo payload > "$tmp/file"; "$signing" sign "$tmp/file"
  check "sign + verify-file: the signer's fingerprint" '[ "$("$signing" verify-file "$tmp/file" "$tmp/file.asc")" = "$fpr" ]'
  echo tampered >> "$tmp/file"
  check "verify-file on a changed file: refused" '! "$signing" verify-file "$tmp/file" "$tmp/file.asc" > /dev/null 2>&1'
  check "no passphrase or key material in the data directory" '[ -z "$(grep -rl "PRIVATE KEY" "$HISTMERSION_DATA_DIR" 2>/dev/null || true)" ]'
  "$signing" off-gpg > /dev/null
  check "off-gpg: provenance off" '"$signing" status | grep -q "GPG provenance: off"'
else
  skip "GPG provenance (gpg is not installed)"
fi
if [ "$(uname -s)" = Darwin ]; then
  cp /usr/bin/true "$tmp/bin-adhoc"
  HISTMERSION_CODESIGN_IDENTITY=- "$signing" codesign "$tmp/bin-adhoc" com.histmersion.test > "$tmp/c.out"
  info="$(codesign -dv "$tmp/bin-adhoc" 2>&1)"
  check "codesign with identity '-': ad hoc, the identifier set, nothing looked up" \
    'grep -q "signed ad hoc" "$tmp/c.out" && echo "$info" | grep -q "Identifier=com.histmersion.test" && echo "$info" | grep -q "Signature=adhoc"'
fi

if [ "$(uname -s)" = Darwin ] && command -v clang >/dev/null 2>&1; then
  echo "tcc-check"
  tfakes="$tmp/tcc-fakes"; mkdir -p "$tfakes" "$tmp/tcc-target"; touch "$tmp/tcc-target/a" "$tmp/tcc-target/b"
  cat > "$tfakes/launchctl" <<SH
#!/bin/bash
echo "launchctl \$*" >> "$tmp/tcc.calls"
case "\$1" in
  print) [ -f "$tmp/tcc.loaded" ]; exit ;;
  bootstrap|kickstart)
    [ "\$1" = bootstrap ] && { touch "$tmp/tcc.loaded"; p="\$3"; } || p="$tmp/tcc-agents/com.histmersion.tcc-check.plist"
    out="\$(plutil -extract StandardOutPath raw -o - "\$p")"
    "\$(plutil -extract ProgramArguments.0 raw -o - "\$p")" "\$(plutil -extract ProgramArguments.1 raw -o - "\$p")" >> "\$out" 2>&1 || true ;;
  bootout) rm -f "$tmp/tcc.loaded" ;;
esac
exit 0
SH
  printf '#!/bin/sh\necho "security $*" >> "%s/tcc.security"\nexit 1\n' "$tmp" > "$tfakes/security"
  chmod +x "$tfakes"/*
  tcc() { PATH="$tfakes:$PATH" HISTMERSION_TCC_DIR="$tmp/tcc-work" HISTMERSION_TCC_AGENTS="$tmp/tcc-agents" \
    HISTMERSION_TCC_TARGET="$tmp/tcc-target" HISTMERSION_TCC_WAIT=5 "$src/tcc-check.sh" "$@"; }
  tcc start --identity - > "$tmp/tcc.out" 2>&1
  check "start: a probe built and signed, a throw-away LaunchAgent (never the server's) run once; it lists the target" \
    'grep -q "probe: variant=1 ALLOWED $tmp/tcc-target: 4 entries" "$tmp/tcc.out" && [ "$(plutil -extract Label raw -o - "$tmp/tcc-agents/com.histmersion.tcc-check.plist")" = com.histmersion.tcc-check ] && grep -q "launchctl bootstrap gui/$(id -u) $tmp/tcc-agents/com.histmersion.tcc-check.plist" "$tmp/tcc.calls"'
  cd1="$(codesign -dvvv "$tmp/tcc-work/histmersion-tcc-probe" 2>&1 | sed -n 's/^CDHash=//p')"
  tcc relink > "$tmp/tcc.out" 2>&1
  cd2="$(codesign -dvvv "$tmp/tcc-work/histmersion-tcc-probe" 2>&1 | sed -n 's/^CDHash=//p')"
  check "relink: a DIFFERENT binary at the same path (new cdhash, same identifier), run again with kickstart, read as persisted" \
    '[ -n "$cd1" ] && [ "$cd1" != "$cd2" ] && grep -q "Identifier=com.histmersion.tcc-probe" <(codesign -dv "$tmp/tcc-work/histmersion-tcc-probe" 2>&1) && grep -q "launchctl kickstart" "$tmp/tcc.calls" && grep -q "variant=2 ALLOWED" "$tmp/tcc.out" && grep -q "PERSISTED" "$tmp/tcc.out"'
  chmod 000 "$tmp/tcc-target"; tcc control > "$tmp/tcc.out" 2>&1; chmod 755 "$tmp/tcc-target"
  check "control: an ad-hoc probe; a denial is reported as the expected outcome" 'grep -q "variant=3 DENIED" "$tmp/tcc.out" && grep -q "as expected" "$tmp/tcc.out"'
  check "result: every answer, newest last" '[ "$(tcc result | grep -c "variant=")" = 3 ]'
  check "the keychain was never touched with an existing identity (no security call)" '[ ! -e "$tmp/tcc.security" ]'
  tcc cleanup > "$tmp/tcc.out" 2>&1
  check "cleanup: the agent unloaded, its plist and the work directory gone, the remaining manual step named" \
    '[ ! -e "$tmp/tcc-agents/com.histmersion.tcc-check.plist" ] && [ ! -e "$tmp/tcc-work" ] && [ ! -e "$tmp/tcc.loaded" ] && grep -q "Files and Folders" "$tmp/tcc.out"'
else
  skip "tcc-check.sh (macOS with clang)"
fi

echo "install-build"
# shellcheck source=../install-build.sh
. "$src/install-build.sh"
check "mode: local by default, as asked otherwise" \
  '[ "$(ib_mode "")" = local ] && [ "$(ib_mode local)" = local ] && [ "$(ib_mode jvm)" = jvm ] && [ "$(ib_mode prebuilt)" = prebuilt ]'
check "mode: an unknown one is refused" '! ib_mode fast >/dev/null 2>&1'

fake_tool() {
  cat > "$1/bin/$2" <<SH
#!/bin/bash
echo "$2 \$*" >> "$tmp/steps"
rc="\$(cat "$tmp/rc.$2.\$1" 2>/dev/null || echo 0)"
if [ "$2" = histmersion-relink ] && [ "\$rc" = 0 ]; then
  mode=native; [ "\$1" = --jvm ] && mode=jvm; d="\${HISTMERSION_HOME:-$1}"
  printf '#!/bin/sh\n# linked %s\n' "\$mode" > "\$d/bin/histmersion-server"; chmod +x "\$d/bin/histmersion-server"
  . "$src/kit-common.sh"; hk_write_build_record "\$d/bin/histmersion-server.build" "\$mode" "\$d/kit" "\$HISTMERSION_DATA_DIR/plugins" relink
fi
exit "\$rc"
SH
  chmod +x "$1/bin/$2"
}
new_dest() {
  rm -rf "$1" "$tmp"/rc.* && mkdir -p "$1/bin" "$1/kit" "$1/libexec"
  printf '#!/bin/sh\n# prebuilt\n' > "$1/bin/histmersion-server"; chmod +x "$1/bin/histmersion-server"
  echo 25.0.5.0.3 > "$1/kit/graalvm-version"; echo kit-jar > "$1/kit/a.jar"
  (cd "$1/kit" && shasum -a 256 a.jar graalvm-version > SHA256SUMS)
  install -m 0644 "$src/kit-common.sh" "$1/libexec/kit-common.sh"
  fake_tool "$1" histmersion-toolchain; fake_tool "$1" histmersion-relink
  : > "$tmp/steps"
}
steps() { tr '\n' ';' < "$tmp/steps"; }
build() {
  ib_rc=0; HISTMERSION_HOME="$1" ib_build "$@" > "$tmp/ib.out" 2>&1 || ib_rc=$?
}
is_prebuilt() { grep -q "# prebuilt" "$1/bin/histmersion-server"; }
fakebin="$tmp/fake-cc"; mkdir -p "$fakebin"
printf '#!/bin/sh\necho /usr/bin/clang\n' > "$fakebin/xcrun"; printf '#!/bin/sh\necho /usr/bin/cc\n' > "$fakebin/cc"
chmod +x "$fakebin"/*
export HISTMERSION_MACHINE_ID=this-machine
rm -rf "$HISTMERSION_DATA_DIR/plugins" "$HISTMERSION_DATA_DIR/toolchain"
dest="$tmp/dest"

new_dest "$dest"; build "$dest" local
check "local (the default): preflight, GraalVM found, relink without a restart" \
  '[ "$ib_rc" = 0 ] && [ "$ib_result" = local ] && [ "$(steps)" = "histmersion-toolchain preflight;histmersion-toolchain path;histmersion-relink --no-restart;" ] && grep -q "# linked native" "$dest/bin/histmersion-server"'
new_dest "$dest"; echo 2 > "$tmp/rc.histmersion-toolchain.path"; build "$dest" local
check "local, no GraalVM yet: provisioned (its size said), then the relink" \
  '[ "$ib_result" = local ] && [ "$(steps)" = "histmersion-toolchain preflight;histmersion-toolchain path;histmersion-toolchain install;histmersion-relink --no-restart;" ] && grep -q "340 MB" "$tmp/ib.out"'
new_dest "$dest"; echo 3 > "$tmp/rc.histmersion-relink.--no-restart"; build "$dest" local
check "local, native-image fails (relink exit 3): the prebuilt binary, the install goes on, the cause said" \
  '[ "$ib_rc" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && grep -q "FALLING BACK to the bundle.s prebuilt binary" "$tmp/ib.out" && grep -q "exit 3" "$tmp/ib.out"'
check "  …and nothing else was tried (no JVM mode)" '[ "$(steps)" = "histmersion-toolchain preflight;histmersion-toolchain path;histmersion-relink --no-restart;" ]'
new_dest "$dest"; echo 2 > "$tmp/rc.histmersion-relink.--no-restart"; build "$dest" local
check "local, the relink's pre-flight or self-check refuses (exit 2): the prebuilt binary" \
  '[ "$ib_rc" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && grep -q "exit 2" "$tmp/ib.out"'
new_dest "$dest"; echo 2 > "$tmp/rc.histmersion-toolchain.path"; echo 2 > "$tmp/rc.histmersion-toolchain.install"; build "$dest" local
check "local, GraalVM cannot be provisioned: the prebuilt binary, no relink" \
  '[ "$ib_rc" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && ! grep -q relink "$tmp/steps" && grep -q "could not be provisioned" "$tmp/ib.out"'
mkdir -p "$HISTMERSION_DATA_DIR/plugins"; echo p > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
new_dest "$dest"; echo 3 > "$tmp/rc.histmersion-relink.--no-restart"; build "$dest" local
check "a fallback with plugins installed says the binary does not hold them, and how to link them" \
  '[ "$ib_result" = prebuilt ] && grep -q "does NOT hold your 1 plugin jar" "$tmp/ib.out" && grep -q "histmersion plugin rebuild" "$tmp/ib.out"'
new_dest "$dest"; rm "$dest/bin/histmersion-server"; echo 3 > "$tmp/rc.histmersion-relink.--no-restart"; build "$dest" local
check "no prebuilt binary to fall back to: the step fails" '[ "$ib_rc" != 0 ]'
rm -rf "$HISTMERSION_DATA_DIR/plugins"

real_toolchain() { install -m 0755 "$src/toolchain.sh" "$1/bin/histmersion-toolchain"; }
new_dest "$dest"; real_toolchain "$dest"
rc_mem=0; PATH="$fakebin:$PATH" HISTMERSION_RELINK_MEMORY_BYTES=$((8 * 1073741824)) HISTMERSION_GRAALVM_PINS="$tmp/pins" \
  HISTMERSION_HOME="$dest" ib_build "$dest" local > "$tmp/ib.out" 2>&1 || rc_mem=$?
check "8 GB of memory (under HISTMERSION_RELINK_MIN_MEMORY_GB): the prebuilt binary, nothing downloaded or linked" \
  '[ "$rc_mem" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && grep -q "LESS than the 16 GB" "$tmp/ib.out" && [ ! -s "$tmp/steps" ] && [ ! -e "$HISTMERSION_DATA_DIR/toolchain/graalvm-ce-25.0.5.0.3" ]'
new_dest "$dest"; real_toolchain "$dest"
rc_sum=0; PATH="$fakebin:$PATH" HISTMERSION_RELINK_MEMORY_BYTES=$((48 * 1073741824)) HISTMERSION_GRAALVM_PINS="$tmp/pins-bad" \
  HISTMERSION_HOME="$dest" ib_build "$dest" local > "$tmp/ib.out" 2>&1 || rc_sum=$?
check "the GraalVM download fails its pinned checksum: the prebuilt binary, no relink" \
  '[ "$rc_sum" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && grep -q "SHA-256 mismatch" "$tmp/ib.out" && [ ! -s "$tmp/steps" ]'
new_dest "$dest"; real_toolchain "$dest"
rc_ok=0; PATH="$fakebin:$PATH" HISTMERSION_RELINK_MEMORY_BYTES=$((48 * 1073741824)) HISTMERSION_GRAALVM_PINS="$tmp/pins" \
  HISTMERSION_HOME="$dest" ib_build "$dest" local > "$tmp/ib.out" 2>&1 || rc_ok=$?
check "enough memory, the pinned download good: GraalVM provisioned, then linked" \
  '[ "$rc_ok" = 0 ] && [ "$ib_result" = local ] && [ -x "$HISTMERSION_DATA_DIR/toolchain/graalvm-ce-25.0.5.0.3/Contents/Home/bin/native-image" ] && [ "$(steps)" = "histmersion-relink --no-restart;" ]'

new_dest "$dest"; build "$dest" local; : > "$tmp/steps"
build "$dest" local
check "reinstalled in place, same kit and plugins: kept, nothing run" '[ "$ib_result" = kept ] && [ ! -s "$tmp/steps" ]'
new_dest "$dest"; . "$src/kit-common.sh"
hk_write_build_record "$dest/bin/histmersion-server.build" native "$dest/kit" "$tmp/no-plugins" bundle
build "$dest" local
check "the bundle's binary was built on this machine from this kit (just install), no plugins: kept" \
  '[ "$ib_result" = kept ] && [ ! -s "$tmp/steps" ] && is_prebuilt "$dest" && grep -q "nothing to build" "$tmp/ib.out"'
HISTMERSION_MACHINE_ID=ci-runner hk_write_build_record "$dest/bin/histmersion-server.build" native "$dest/kit" "$tmp/no-plugins" bundle
build "$dest" local
check "…built on ANOTHER machine (a CI bundle): linked here" '[ "$ib_result" = local ] && grep -q "linked on another machine" "$tmp/ib.out"'
mkdir -p "$HISTMERSION_DATA_DIR/plugins"; echo p > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
new_dest "$dest"; hk_write_build_record "$dest/bin/histmersion-server.build" native "$dest/kit" "$tmp/no-plugins" bundle
build "$dest" local
check "…with a plugin jar installed: linked here (the bundle's binary lacks it)" '[ "$ib_result" = local ] && grep -q "linked with other plugins" "$tmp/ib.out"'
prev="$tmp/prev"; new_dest "$prev"; build "$prev" local
new_dest "$dest"; build "$dest" local "$prev"
check "a reinstall of the same bundle: the previous install's binary is carried over, nothing linked" \
  '[ "$ib_result" = reused ] && [ ! -s "$tmp/steps" ] && grep -q "# linked native" "$dest/bin/histmersion-server" && cmp -s "$prev/bin/histmersion-server.build" "$dest/bin/histmersion-server.build"'
check "  …and the bundle's own binary is kept as .prev (plugin rollback goes back to it)" 'grep -q "# prebuilt" "$dest/bin/histmersion-server.prev"'
echo changed > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
new_dest "$dest"; build "$dest" local "$prev"
check "a plugin jar changed since: linked again" '[ "$ib_result" = local ] && grep -q "histmersion-relink --no-restart" "$tmp/steps"'
new_dest "$dest"; echo other > "$dest/kit/a.jar"; (cd "$dest/kit" && shasum -a 256 a.jar graalvm-version > SHA256SUMS)
build "$prev" local; : > "$tmp/steps"; build "$dest" local "$prev"
check "a new kit (an update): linked again" '[ "$ib_result" = local ] && grep -q "histmersion-relink --no-restart" "$tmp/steps"'
rm -rf "$HISTMERSION_DATA_DIR/plugins"

new_dest "$dest"; build "$dest" prebuilt
check "prebuilt: nothing run, the bundle's binary" '[ "$ib_rc" = 0 ] && [ "$ib_result" = prebuilt ] && [ ! -s "$tmp/steps" ] && is_prebuilt "$dest"'
mkdir -p "$HISTMERSION_DATA_DIR/plugins"; echo p > "$HISTMERSION_DATA_DIR/plugins/hello-0.1.0.jar"
new_dest "$dest"; build "$dest" prebuilt
check "prebuilt with plugins installed: says they are not in it" '[ "$ib_result" = prebuilt ] && grep -q "does NOT hold the 1 plugin jar" "$tmp/ib.out"'
rm -rf "$HISTMERSION_DATA_DIR/plugins"
new_dest "$dest"; build "$dest" jvm
check "jvm: a JDK of the kit's major already here (the provisioned GraalVM), the relink switches to JVM mode, nothing provisioned" \
  '[ "$ib_result" = jvm ] && [ "$(steps)" = "histmersion-relink --jvm --no-restart;" ] || { sed "s/^/    /" "$tmp/ib.out"; steps; false; }'
rm -rf "$HISTMERSION_DATA_DIR/toolchain"
new_dest "$dest"; build "$dest" jvm
check "jvm, no JDK here: the toolchain is asked for one, then the relink switches to JVM mode" \
  '[ "$ib_result" = jvm ] && [ "$(steps)" = "histmersion-toolchain path;histmersion-relink --jvm --no-restart;" ] || { sed "s/^/    /" "$tmp/ib.out"; steps; false; }'
new_dest "$dest"; echo 2 > "$tmp/rc.histmersion-toolchain.path"; echo 2 > "$tmp/rc.histmersion-toolchain.install"; build "$dest" jvm
check "jvm, no JDK can be provisioned: the prebuilt binary instead, the install goes on" \
  '[ "$ib_rc" = 0 ] && [ "$ib_result" = prebuilt ] && is_prebuilt "$dest" && [ "$(steps)" = "histmersion-toolchain path;histmersion-toolchain install;" ]'

echo "installer"
ihome="$tmp/ihome"; ibundle="$tmp/ibundle"; ifakes="$tmp/ifakes"
rm -rf "$ihome" "$ibundle" "$ifakes"; new_dest "$ibundle"; mkdir -p "$ihome" "$ifakes" "$ibundle/pg/bin"
printf '#!/bin/sh\nexit 0\n' > "$ibundle/pg/bin/pg_ctl"; printf '#!/bin/sh\nexit 0\n' > "$ibundle/bin/histmersion"
printf '#!/bin/sh\necho "signing $*" >> "%s/steps"\n' "$tmp" > "$ibundle/bin/histmersion-signing"
chmod +x "$ibundle/pg/bin/pg_ctl" "$ibundle/bin/histmersion" "$ibundle/bin/histmersion-signing"
printf '#!/bin/sh\necho "launchctl $*" >> "%s/svc"\ncase "$1" in print) exit 1;; esac\nexit 0\n' "$tmp" > "$ifakes/launchctl"
printf '#!/bin/sh\necho "systemctl $*" >> "%s/svc"\ncase "$*" in *is-active*) exit 3;; esac\nexit 0\n' "$tmp" > "$ifakes/systemctl"
printf '#!/bin/sh\nexit 0\n' > "$ifakes/curl"
cp "$fakebin"/* "$ifakes/"; chmod +x "$ifakes"/*
installer="$src/install-linux.sh"; [ "$(uname -s)" = Darwin ] && installer="$src/install-macos.sh"
irc=0
env -i HOME="$ihome" USER="${USER:-test}" TMPDIR="$tmp" PATH="$ifakes:/usr/bin:/bin:/usr/sbin:/sbin" \
  HISTMERSION_INSTALL_DIR="$ihome/opt/histmersion" HISTMERSION_BIN_DIR="$ihome/bin" HISTMERSION_MACHINE_ID=this-machine \
  bash "$installer" "$ibundle" > "$tmp/install.out" 2>&1 || irc=$?
idata="$ihome/.local/share/histmersion"; [ "$(uname -s)" = Darwin ] && idata="$ihome/Library/Application Support/Histmersion"
check "the installer, no plugins directory, set -o pipefail: completes (exit 0)" \
  '[ "$irc" = 0 ] && [ ! -e "$idata/plugins" ] || { sed "s/^/    /" "$tmp/install.out"; false; }'
check "  …linking the server on this machine by default (preflight, relink), the service started" \
  'grep -q "histmersion-toolchain preflight" "$tmp/steps" && grep -q "histmersion-relink --no-restart" "$tmp/steps" && grep -q "# linked native" "$ihome/opt/histmersion/bin/histmersion-server" && grep -qE "launchctl bootstrap|systemctl --user enable" "$tmp/svc"'
check "  …and the installer explains its options (--help)" \
  'bash "$installer" --help > "$tmp/help.out" && grep -q -- "--prebuilt takes the bundle.s binary" "$tmp/help.out"'
unset HISTMERSION_MACHINE_ID

if [ "${HISTMERSION_TEST_KEYCHAIN:-}" = 1 ] && [ "$(uname -s)" = Darwin ]; then
  echo "temporary keychain"
  export HOME="$real_home"
  kc="$tmp/test.keychain-db"; kpw="test-$$"
  security create-keychain -p "$kpw" "$kc"
  security unlock-keychain -p "$kpw" "$kc"
  saved="$(security list-keychains -d user | sed 's/^[[:space:]]*"\(.*\)"$/\1/')"
  restore() {
    # shellcheck disable=SC2086
    printf '%s\n' "$saved" | tr '\n' '\0' | xargs -0 security list-keychains -d user -s
    security delete-keychain "$kc" 2>/dev/null || true
  }
  trap 'restore; cleanup' EXIT
  HISTMERSION_KEYCHAIN="$kc" "$src/codesign-identity-macos.sh" "Histmersion Test Identity" > "$tmp/k.out"
  security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$kpw" "$kc" >/dev/null 2>&1
  printf '%s\n' "$saved" "$kc" | tr '\n' '\0' | xargs -0 security list-keychains -d user -s
  cp /usr/bin/true "$tmp/b1"; cp /usr/bin/false "$tmp/b2"
  for b in b1 b2; do
    HISTMERSION_CODESIGN_IDENTITY="Histmersion Test Identity" HISTMERSION_CODESIGN_KEYCHAIN="$kc" \
      "$signing" codesign "$tmp/$b" com.histmersion.server > "$tmp/$b.out"
  done
  dr() { codesign -d -r- "$1" 2>&1 | sed -n 's/^\(# \)\{0,1\}designated => //p'; }
  cdhash() { codesign -dvvv "$1" 2>&1 | sed -n 's/^CDHash=//p'; }
  dr1="$(dr "$tmp/b1")"; dr2="$(dr "$tmp/b2")"
  check "signed with the untrusted identity (the default since #3647: no trust setting)" \
    'grep -q "signed as \"Histmersion Test Identity\"" "$tmp/b1.out" && ! grep -q "trusting it" "$tmp/k.out"'
  check "two different binaries (two cdhashes)" '[ -n "$(cdhash "$tmp/b1")" ] && [ "$(cdhash "$tmp/b1")" != "$(cdhash "$tmp/b2")" ]'
  check "the designated requirement is the same for both (the identifier and the certificate, not a cdhash)" \
    '[ -n "$dr1" ] && [ "$dr1" = "$dr2" ] && echo "$dr1" | grep -q "identifier \"com.histmersion.server\" and certificate leaf = H" && ! echo "$dr1" | grep -q cdhash'
  check "each binary satisfies the OTHER's designated requirement (what a TCC grant re-checks after a relink)" \
    'codesign --verify -R "=$dr1" "$tmp/b2" 2>/dev/null && codesign --verify -R "=$dr2" "$tmp/b1" 2>/dev/null'
  cp /usr/bin/true "$tmp/a1"; cp /usr/bin/false "$tmp/a2"
  for b in a1 a2; do HISTMERSION_CODESIGN_IDENTITY=- "$signing" codesign "$tmp/$b" com.histmersion.server > /dev/null; done
  check "control: signed ad hoc, the two binaries' requirements differ (cdhash) and neither satisfies the identity's" \
    '[ "$(dr "$tmp/a1")" != "$(dr "$tmp/a2")" ] && dr "$tmp/a1" | grep -q cdhash && ! codesign --verify -R "=$dr1" "$tmp/a1" 2>/dev/null && ! codesign --verify -R "=$(dr "$tmp/a1")" "$tmp/a2" 2>/dev/null'
  if [ -x "$tmp/tcc-fakes/launchctl" ]; then
    mkdir -p "$tmp/tcc-lfakes"; cp "$tmp/tcc-fakes/launchctl" "$tmp/tcc-lfakes/"; rm -f "$tmp/tcc.loaded"
    tcck() { PATH="$tmp/tcc-lfakes:$PATH" HISTMERSION_TCC_DIR="$tmp/tcc-work" HISTMERSION_TCC_AGENTS="$tmp/tcc-agents" \
      HISTMERSION_TCC_TARGET="$tmp/tcc-target" HISTMERSION_TCC_WAIT=5 "$src/tcc-check.sh" "$@"; }
    tcck start > "$tmp/tcc.out" 2>&1; d1="$(dr "$tmp/tcc-work/histmersion-tcc-probe")"
    tcck relink > "$tmp/tcc2.out" 2>&1; d2="$(dr "$tmp/tcc-work/histmersion-tcc-probe")"
    check "tcc-check start/relink: an untrusted identity in its own temporary keychain; one certificate requirement for both probes" \
      'grep -q "variant=1 ALLOWED" "$tmp/tcc.out" && grep -q "variant=2 ALLOWED" "$tmp/tcc2.out" && [ "$d1" = "$d2" ] && echo "$d1" | grep -q "certificate leaf" && ! grep -q "trusting it" "$tmp/tcc.out"'
    check "  …the search list as it was after each signing" \
      '! grep -q "WARNING" "$tmp/tcc.out" "$tmp/tcc2.out" && ! security list-keychains -d user | grep -q tcc-check'
    tcck cleanup > /dev/null 2>&1
    check "  …and cleanup deleted its keychain" '[ ! -e "$tmp/tcc-work" ]'
  fi
  restore
  trap cleanup EXIT
  check "the user's keychain search list is restored exactly" \
    '[ "$(security list-keychains -d user | sed "s/^[[:space:]]*\"\(.*\)\"$/\1/")" = "$saved" ]'
  check "the temporary keychain is gone" '[ ! -e "$kc" ]'
  export HOME="$tmp/home"
else
  skip "temporary-keychain code signing (HISTMERSION_TEST_KEYCHAIN=1 on macOS)"
fi

echo "$passed passed, $failed failed, $skipped skipped"
[ "$failed" -eq 0 ]
