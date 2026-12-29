#!/usr/bin/env bash
# bin/histmersion-relink — link the server again with the user's plugins (docs/user-guide/plugins/installing.md).
#
#   histmersion-relink [--no-restart] [--unsigned] [--ignore-memory]   relink, swap, restart, check health
#   histmersion-relink --check                                         the pre-flight alone
#   histmersion-relink --jvm [--no-restart]                            switch to JVM mode instead (no build)
#   histmersion-relink --rollback [--no-restart]                       back to the previous binary
#   histmersion-relink --status                                        the plugins against the installed binary
#   histmersion-relink --describe [--lib <dir>] [--repo <url|dir>]… <jar>   what a jar provides and asks for
#   histmersion-relink --inventory                                     the added plugins on the JVM, with your settings
#   histmersion-relink --resolve [--lib <dir>] [--repo <url|dir>]… [--check] [<jar>…]
#                                                                      the plugins' dependencies into lib/
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
common="$here/../libexec/kit-common.sh"; [ -f "$common" ] || common="$here/kit-common.sh"
# shellcheck source=kit-common.sh
. "$common"

install="${HISTMERSION_HOME:-$(cd "$here/.." && pwd)}"
kit="$install/kit"
bin="$install/bin"
server="$bin/histmersion-server"
data="$(hk_data_dir)"
plugins="$(hk_plugins_dir)"
signing="$here/histmersion-signing"; [ -x "$signing" ] || signing="$here/signing.sh"
mode=relink restart=1 unsigned="" ignore_memory=""
describe=() resolve=()
while [ $# -gt 0 ]; do
  case "$1" in
    --no-restart) restart="" ;;
    --unsigned) unsigned=1 ;;
    --ignore-memory) ignore_memory=1 ;;
    --check) mode=check ;;
    --jvm) mode=jvm ;;
    --rollback) mode=rollback ;;
    --status) mode=status ;;
    --inventory) mode=inventory ;;
    --describe) mode=describe; shift; describe=("$@"); break ;;
    --resolve) mode=resolve; shift; resolve=("$@"); break ;;
    -h|--help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "histmersion-relink: unknown argument '$1' (--help)" >&2; exit 1 ;;
  esac
  shift
done

[ -f "$kit/kit.json" ] && [ -f "$kit/classpath" ] || hk_die 2 "no relink kit at $kit — this bundle predates plugins, or it is not a Histmersion bundle"
graalvm_version="$(cat "$kit/graalvm-version")"
main_class="$(cat "$kit/main-class")"
kit_cp() {
  local n out=""
  while IFS= read -r n; do [ -n "$n" ] && out="$out${out:+:}$kit/lib/$n"; done < "$kit/classpath"
  printf '%s' "$out"
}
jh=""
need_java() {
  [ -n "$jh" ] && return 0
  jh="$(hk_find_java "$graalvm_version")" \
    || hk_die 2 "no JDK ${graalvm_version%%.*} found — run histmersion-toolchain install (or set HISTMERSION_JAVA_HOME)"
}
need_kit() {
  hk_check_kit "$kit" \
    || hk_die 2 "the kit at $kit is inconsistent or does not match its SHA256SUMS (a file changed or is missing) — reinstall the bundle"
}
inventory() {
  local out="$1" log="$2" cp="$3" rc=0
  shift 3
  "$jh/bin/java" -cp "$cp" "$main_class" --plugins "$out" > "$log" 2>&1 || rc=$?
  [ "$rc" = 0 ] && [ -f "$out" ] || { tail -20 "$log" >&2; return 1; }
}
inventory_problems() {
  awk -F '\t' '$1 == "plugin" && ($5 == "failed" || $5 == "refused") {print "  " $2 " " $3 " — " $5 ": " $6}
    $1 == "approval" {print "  " $2 " asks for grants awaiting your approval (sha256:" $3 "): histmersion plugin approve " $2}' "$1"
}
inventory_summary() {
  awk -F '\t' '$1 == "plugin" {print "  " $2 " " $3 " (SPI " $4 ") — " $5 ($6 == "" ? "" : ": " $6)}' "$1"
}
inventory_ids() {
  awk -F '\t' '$1 == "plugin" && $5 == "registered" {print $2}' "$1" | LC_ALL=C sort
}
jars=()
while IFS= read -r j; do jars+=("$j"); done < <(hk_plugin_jars "$plugins")

if [ "$mode" = resolve ]; then
  need_java
  lib="$plugins/lib" opts=() named=()
  while [ "${#resolve[@]}" -gt 0 ]; do
    case "${resolve[0]}" in
      --lib) lib="${resolve[1]:?--lib needs a directory}"; resolve=("${resolve[@]:2}") ;;
      --repo) opts+=(--repo "${resolve[1]:?--repo needs a repository}"); resolve=("${resolve[@]:2}") ;;
      --check) opts+=(--check); resolve=("${resolve[@]:1}") ;;
      -*) hk_die 1 "--resolve: unknown option ${resolve[0]}" ;;
      *) named+=("${resolve[0]}"); resolve=("${resolve[@]:1}") ;;
    esac
  done
  [ "${#named[@]}" -gt 0 ] || named=(${jars[@]+"${jars[@]}"})
  if [ "${#named[@]}" -eq 0 ]; then rm -rf "$lib"; echo "no plugin jars: nothing to resolve"; exit 0; fi
  rc=0; hk_resolve "$jh" "$install" "$lib" ${opts[@]+"${opts[@]}"} ${named[@]+"${named[@]}"} || rc=$?
  exit "$rc"
fi

if [ "$mode" = describe ]; then
  lib="" opts=() named=()
  while [ "${#describe[@]}" -gt 0 ]; do
    case "${describe[0]}" in
      --lib) lib="${describe[1]:?--lib needs a directory}"; describe=("${describe[@]:2}") ;;
      --repo) opts+=(--repo "${describe[1]:?--repo needs a repository}"); describe=("${describe[@]:2}") ;;
      -*) hk_die 1 "--describe: unknown option ${describe[0]}" ;;
      *) named+=("${describe[0]}"); describe=("${describe[@]:1}") ;;
    esac
  done
  [ "${#named[@]}" = 1 ] || hk_die 1 "--describe needs one jar"
  jar="${named[0]}"
  [ -f "$jar" ] || hk_die 4 "no such jar: $jar"
  need_java
  need_kit
  scratch="$(mktemp -d "${TMPDIR:-/tmp}/histmersion-describe.XXXXXX")"
  trap 'rm -rf "$scratch"' EXIT
  [ -n "$lib" ] || lib="$scratch/lib"
  rc=0; hk_resolve "$jh" "$install" "$lib" ${opts[@]+"${opts[@]}"} "$jar" >&2 || rc=$?
  [ "$rc" = 0 ] || hk_die "$rc" "the jar's dependencies could not be resolved (above)"
  cp="$(kit_cp):$jar"
  if [ -f "$lib/classpath" ]; then
    while IFS= read -r n; do
      if [ -n "$n" ]; then cp="$cp:$lib/$n"; printf 'dependency\t%s\n' "$n"; fi
    done < "$lib/classpath"
  fi
  inventory "$scratch/report.tsv" "$scratch/report.log" "$cp" || hk_die 3 "the server could not describe $(basename "$jar") on the JVM (above)"
  cat "$scratch/report.tsv"
  exit 0
fi

if [ "$mode" = inventory ]; then
  need_java
  need_kit
  scratch="$(mktemp -d "${TMPDIR:-/tmp}/histmersion-inventory.XXXXXX")"
  trap 'rm -rf "$scratch"' EXIT
  cp="$(kit_cp)"
  for j in ${jars[@]+"${jars[@]}"}; do cp="$cp:$j"; done
  while IFS= read -r d; do cp="$cp:$d"; done < <(hk_plugin_deps "$plugins")
  inventory "$scratch/report.tsv" "$scratch/report.log" "$cp" || hk_die 3 "the server could not load the plugins on the JVM (above)"
  cat "$scratch/report.tsv"
  exit 0
fi

if [ "$mode" = status ]; then
  echo "plugins directory: $plugins (${#jars[@]} jar(s))"
  for j in ${jars[@]+"${jars[@]}"}; do echo "  $(basename "$j")"; done
  rec="$server.build"
  if [ ! -f "$rec" ]; then
    echo "binary: no build record (the bundle's own, or linked before records)"
    [ "${#jars[@]}" = 0 ] && echo "state: current" || echo "state: rebuild needed (histmersion plugin rebuild)"
    exit 0
  fi
  echo "binary: $(hk_record_value "$rec" mode), $(hk_record_value "$rec" origin), built $(hk_record_value "$rec" built)"
  if [ "$(hk_record_value "$rec" mode)" = jvm ]; then
    if [ "$(hk_record_value "$rec" plugins)" = "$(hk_plugins_fingerprint "$plugins")" ]; then echo "state: current (JVM mode)"
    else echo "state: restart needed (JVM mode finds the plugins at each start)"; fi
  elif why="$(hk_build_current "$server" "$kit" "$plugins")"; then echo "state: current"
  else echo "state: rebuild needed ($why; histmersion plugin rebuild)"; fi
  if [ -n "$(hk_gpg_key)" ]; then
    if "$signing" verify-plugins >/dev/null 2>&1; then echo "signing: GPG $(hk_gpg_key), plugins directory verified"
    else echo "signing: GPG $(hk_gpg_key), the plugins directory does NOT match its signed manifest"; fi
  else echo "signing: off"; fi
  exit 0
fi

mkdir -p "$plugins" "$data/logs"
lock="$plugins/.relink.lock"
hk_lock "$lock" || hk_die 2 "another relink holds $lock (pid $(cat "$lock/pid" 2>/dev/null))"
work="$install/.relink"
cleanup() { rm -rf "$work"; hk_unlock "$lock"; }
trap cleanup EXIT
rm -rf "$work" && mkdir -p "$work/plugins"
log="$data/logs/relink.log"
step() { echo "→ $*"; echo "$(date '+%F %T') $*" >> "$log"; }

records="histmersion-server histmersion-server.plugin-set.json histmersion-server.sha256 histmersion-server.sha256.asc histmersion-server.build"
put_back() {
  local f
  for f in $records; do
    if [ -e "$bin/$f.prev" ]; then mv -f "$bin/$f.prev" "$bin/$f"
    elif [ "$f" != histmersion-server ]; then rm -f "$bin/$f"; fi
  done
}
swap_in() {
  local f
  for f in $records; do
    rm -f "$bin/$f.prev"
    [ -e "$bin/$f" ] && mv -f "$bin/$f" "$bin/$f.prev"
  done
  mv -f "$1" "$server"
  cp "$2" "$bin/histmersion-server.plugin-set.json"
  [ -f "$work/histmersion-server.sha256" ] && cp "$work/histmersion-server.sha256" "$bin/"
  [ -f "$work/histmersion-server.sha256.asc" ] && cp "$work/histmersion-server.sha256.asc" "$bin/"
  [ -f "$work/histmersion-server.build" ] && cp "$work/histmersion-server.build" "$bin/"
  return 0
}
restart_and_check() {
  [ -n "$restart" ] || { echo "  not restarted (--no-restart): the service runs the old binary until it restarts"; return 0; }
  [ "$(hk_service_kind)" = none ] && { echo "  no service (HISTMERSION_SERVICE=none)"; return 0; }
  step "restart the service and wait for /api/health (up to ${HISTMERSION_RELINK_HEALTH_SECONDS:-120} s)"
  hk_service_restart || return 1
  hk_wait_healthy "${HISTMERSION_RELINK_HEALTH_SECONDS:-120}" || { echo "  /api/health did not answer" >&2; return 1; }
  echo "  healthy"
}

sign_checksum() {
  [ -n "$(hk_gpg_key)" ] || return 0
  (cd "$work" && hk_sha256 "$(basename "$1")" | sed 's/$/  histmersion-server/' > histmersion-server.sha256)
  if "$signing" sign "$work/histmersion-server.sha256"; then echo "  binary checksum signed with GPG key $(hk_gpg_key)"
  elif [ -n "$unsigned" ]; then
    echo "  warning: could not sign the binary's checksum — going on (--unsigned); with provenance on the service will not start it"
    rm -f "$work/histmersion-server.sha256"
  else hk_die 3 "could not sign the binary's checksum with GPG key $(hk_gpg_key) — pass --unsigned to relink without"; fi
}

plugin_set_record() {
  local out="$1" set_mode="$2" spi="$3" listing="$4" j first=1 provided version
  version="$(sed -n 's/.*"version" *: *"\([^"]*\)".*/\1/p' "$kit/kit.json" | head -1 | sed 's/[\\"]/_/g')"
  { printf '{"digest":"%s","spiVersion":%s,"mode":"%s"' "$(hk_plugins_fingerprint "$plugins")" "$spi" "$set_mode"
    if [ -n "$version" ]; then printf ',"kit":"%s"' "$version"; fi
    printf ',"linkedAt":"%s","jars":[' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
    for j in ${jars[@]+"${jars[@]}"}; do
      [ -n "$first" ] || printf ','
      first=""
      provided="$(awk -F '\t' -v jar="$(basename "$j")" \
        '$1 == "jar" && $3 == jar {gsub(/[\\"]/, "_", $2); printf "%s\"%s\"", (n++ ? "," : ""), $2}' "$listing")"
      printf '{"file":"%s","sha256":"%s","plugins":[%s]}' "$(basename "$j" | sed 's/[\\"]/_/g')" "$(hk_sha256 "$j")" "$provided"
    done
    printf '],"dependencies":['
    first=1
    for j in ${deps[@]+"${deps[@]}"}; do
      [ -n "$first" ] || printf ','
      first=""
      printf '{"file":"%s","sha256":"%s"}' "$(basename "$j" | sed 's/[\\"]/_/g')" "$(hk_sha256 "$j")"
    done
    printf ']}\n'; } > "$out"
}

if [ "$mode" = rollback ]; then
  [ -e "$server.prev" ] || hk_die 2 "no previous binary ($server.prev) to roll back to"
  if [ -n "$(hk_gpg_key)" ] && ! why="$(hk_verify_binary "$server.prev" "$bin/histmersion-server.sha256.prev" "$bin/histmersion-server.sha256.asc.prev" "$(hk_gpg_key)")"; then
    hk_die 2 "the previous binary is not verified ($why) — the service would not start it; if you trust it: histmersion-signing sign-binary, then roll back"
  fi
  step "roll back to the previous binary"
  for f in $records; do
    if [ -e "$bin/$f.prev" ]; then
      [ -e "$bin/$f" ] && mv -f "$bin/$f" "$work/$f.swap"
      mv -f "$bin/$f.prev" "$bin/$f"
      [ -e "$work/$f.swap" ] && mv -f "$work/$f.swap" "$bin/$f.prev"
    elif [ -e "$bin/$f" ]; then
      mv -f "$bin/$f" "$bin/$f.prev"
    fi
  done
  restart_and_check || hk_die 4 "the rolled-back binary did not come up — see $data/logs/server.log"
  echo "rolled back (the replaced binary is now $server.prev)"
  exit 0
fi

need_java

step "kit: $(sed -n 's/.*"version" *: *"\([^"]*\)".*/\1/p' "$kit/kit.json" | head -1), GraalVM $graalvm_version"
need_kit

need_native=""; [ "$mode" = relink ] && need_native=1
if [ -n "$need_native" ]; then
  gv="$(hk_find_graalvm "$graalvm_version")" \
    || hk_die 2 "GraalVM CE $graalvm_version with native-image not found — run histmersion-toolchain install (or set HISTMERSION_GRAALVM_HOME); JVM mode needs no build: histmersion-relink --jvm"
  hk_cc >/dev/null || hk_die 2 "no C toolchain — $( [ "$(hk_os)" = macos ] && echo "xcode-select --install" || echo "install gcc, glibc-devel/zlib headers (build-essential zlib1g-dev)")"
  min_gb="${HISTMERSION_RELINK_MIN_MEMORY_GB:-16}"
  mem="$(hk_mem_bytes)"
  if [ "$((mem / 1073741824))" -lt "$min_gb" ] && [ -z "$ignore_memory" ]; then
    hk_die 2 "$((mem / 1073741824)) GB of memory; a relink peaks near 13.5 GB (needs ${min_gb}) — use JVM mode (histmersion-relink --jvm) or --ignore-memory"
  fi
  free_kb="$(hk_free_kb "$install")"
  [ "${free_kb:-0}" -ge 1048576 ] || hk_die 2 "less than 1 GB free under $install — a relink writes a ~210 MB binary and keeps the previous one"
  echo "  GraalVM $gv · cc $(hk_cc) · $((mem / 1073741824)) GB memory"
fi

if [ -n "$(hk_gpg_key)" ]; then
  if "$signing" verify-plugins >/dev/null 2>&1; then echo "  plugins directory: signed manifest verified"
  elif [ -n "$unsigned" ]; then echo "  warning: the plugins directory does not match its signed manifest — going on (--unsigned)"
  else hk_die 2 "the plugins directory does not match its signed manifest ($("$signing" verify-plugins 2>&1 | tail -1)) — approve a dropped-in jar with histmersion plugin add <it>, or pass --unsigned"
  fi
fi

step "pre-flight: ${#jars[@]} plugin jar(s) in $plugins"
if [ "${#jars[@]}" -gt 0 ]; then
  deps_out="$(hk_resolve "$jh" "$install" "$plugins/lib" "${jars[@]}" 2>&1)" && rc=0 || rc=$?
  printf '%s\n' "$deps_out" | sed '/^$/d; s/^/  /'
  [ "$rc" = 0 ] || hk_die 2 "pre-flight: the plugins' dependencies could not be resolved (above); nothing was built"
elif [ -d "$plugins/lib" ]; then
  rm -rf "$plugins/lib"
fi
deps=()
while IFS= read -r d; do deps+=("$d"); done < <(hk_plugin_deps "$plugins")
cp_plugins=""
for j in ${jars[@]+"${jars[@]}"} ${deps[@]+"${deps[@]}"}; do cp_plugins="$cp_plugins:$j"; done
inventory "$work/jvm-plugins.tsv" "$work/jvm-plugins.log" "$(kit_cp)$cp_plugins" \
  || hk_die 2 "pre-flight: the server could not load the plugins on the JVM (above); nothing was built"
inventory_summary "$work/jvm-plugins.tsv"
problems="$(inventory_problems "$work/jvm-plugins.tsv")"
[ -z "$problems" ] || { printf '%s\n' "$problems" >&2; hk_die 2 "pre-flight: a plugin does not register on the JVM (above); nothing was built"; }
spi="$(awk -F '\t' '$1 == "spi" {print $2; exit}' "$work/jvm-plugins.tsv")"
[ -n "$spi" ] || hk_die 2 "pre-flight: the server's inventory names no SPI generation"
set_mode=native; [ "$mode" = jvm ] && set_mode=jvm
plugin_set_record "$work/plugin-set.json" "$set_mode" "$spi" "$work/jvm-plugins.tsv"
[ "$mode" = check ] && { echo "pre-flight passed: ${#jars[@]} plugin jar(s), ${#deps[@]} dependency jar(s)"; exit 0; }

if [ "$mode" = jvm ]; then
  step "switch to JVM mode"
  cp "$bin/histmersion-server-jvm" "$work/histmersion-server.new"
  chmod 0755 "$work/histmersion-server.new"
  sign_checksum "$work/histmersion-server.new"
  hk_write_build_record "$work/histmersion-server.build" jvm "$kit" "$plugins" relink
  swap_in "$work/histmersion-server.new" "$work/plugin-set.json"
  restart_and_check || { put_back; hk_service_restart >/dev/null 2>&1 || true; hk_die 4 "JVM mode did not come up; the previous binary is back"; }
  echo "JVM mode: bin/histmersion-server runs the kit on the JVM; plugins are found at each start"
  exit 0
fi

patched=""
linked=(${jars[@]+"${jars[@]}"} ${deps[@]+"${deps[@]}"})
if [ "${#linked[@]}" -gt 0 ]; then
  step "Sloth: ${#jars[@]} plugin jar(s), ${#deps[@]} dependency jar(s)"
  hierarchy="$(kit_cp)"
  for j in "${linked[@]}"; do cp "$j" "$work/plugins/"; hierarchy="$hierarchy:$work/plugins/$(basename "$j")"; done
  for j in "${linked[@]}"; do
    "$jh/bin/java" -jar "$kit/tools/sloth.jar" "$work/plugins/$(basename "$j")" --hierarchy-classpath "$hierarchy" >> "$log" 2>&1 \
      || hk_die 3 "Sloth failed on $(basename "$j") — see $log"
  done
  pairs=()
  for j in "${linked[@]}"; do pairs+=("$j" "$work/plugins/$(basename "$j")"); done
  "$jh/bin/java" "$kit/tools/SlothVerify.java" "$hierarchy" "${pairs[@]}" >> "$log" 2>&1 \
    || hk_die 3 "Sloth verify: a plugin class stays unverifiable — see $log"
  for j in "${linked[@]}"; do patched="$patched:$work/plugins/$(basename "$j")"; done
fi

xmx=(); [ -n "${HISTMERSION_NATIVE_XMX:-}" ] && xmx=("-J-Xmx$HISTMERSION_NATIVE_XMX")
step "native-image (about 2 minutes and up to 12 GB of memory; log: $log)"
start=$(date +%s)
rc=0
(cd "$work" && "$gv/bin/native-image" ${xmx[@]+"${xmx[@]}"} "@$kit/native-image.args" -cp "$(kit_cp)$patched" \
  -o "$work/histmersion-server.new" "$main_class") >> "$log" 2>&1 || rc=$?
[ "$rc" = 0 ] && [ -x "$work/histmersion-server.new" ] || { tail -20 "$log" >&2; hk_die 3 "native-image failed (exit $rc) — the current binary is unchanged; JVM mode works with the same plugins: histmersion-relink --jvm"; }
peak="$(grep -o 'Peak RSS: [0-9.,]*[A-Z]*' "$log" | tail -1 || true)"
echo "  built in $(( $(date +%s) - start )) s${peak:+ · $peak}"

step "self-check of the new binary"
rc=0
"$work/histmersion-server.new" --self-check > "$work/self-check.out" 2>&1 || rc=$?
[ "$rc" = 0 ] || { cat "$work/self-check.out" >> "$log"; tail -5 "$work/self-check.out" >&2; hk_die 3 "the new binary's self-check failed — the current binary is unchanged"; }
rc=0
"$work/histmersion-server.new" --plugins "$work/native-plugins.tsv" > "$work/native-plugins.log" 2>&1 || rc=$?
if [ "$rc" != 0 ] || [ ! -f "$work/native-plugins.tsv" ]; then
  cat "$work/native-plugins.log" >> "$log"
  hk_die 3 "the new binary could not list its plugins — the current binary is unchanged"
fi
inventory_summary "$work/native-plugins.tsv"
if [ "$(inventory_ids "$work/native-plugins.tsv")" != "$(inventory_ids "$work/jvm-plugins.tsv")" ]; then
  inventory_problems "$work/native-plugins.tsv" >&2
  hk_die 3 "the new binary does not register the plugins the JVM did (a plugin without its own reachability metadata fails here) — the current binary is unchanged"
fi

"$signing" codesign "$work/histmersion-server.new" com.histmersion.server | sed 's/^/  /'
sign_checksum "$work/histmersion-server.new"

hk_write_build_record "$work/histmersion-server.build" native "$kit" "$plugins" relink

step "swap: $server (the current one kept as .prev)"
swap_in "$work/histmersion-server.new" "$work/plugin-set.json"
if ! restart_and_check; then
  step "the new binary did not come up — putting the previous one back"
  put_back
  hk_service_restart >/dev/null 2>&1 || true
  hk_wait_healthy "${HISTMERSION_RELINK_HEALTH_SECONDS:-120}" || true
  hk_die 4 "rolled back to the previous binary; the failed one's log: $data/logs/server.log"
fi
echo "relinked: ${#jars[@]} plugin jar(s), ${#deps[@]} dependency jar(s); histmersion plugin rollback undoes it"
