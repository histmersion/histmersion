# shellcheck source=install-build.sh
. "$here/install-build.sh"
# shellcheck source=user-config.sh
. "$here/user-config.sh"
# shellcheck source=launchagent-env.sh
. "$here/launchagent-env.sh"

cleanup_install() {
  local rc=$?
  if [ "$prepared" = 0 ] && [ "$staged" = 1 ]; then
    if [ -e "$dest" ]; then
      if [ -n "$move" ] && [ ! -e "$src" ]; then mv "$dest" "$src"
      else mv "$dest" "$work/failed-install"; fi
    fi
    if [ -n "$prev" ]; then mv "$prev" "$dest"; fi
  fi
  rm -rf "$work"
  exit "$rc"
}

install_bundle() (
  set -euo pipefail
  local platform="$1"; shift
  local src dest bindir data service label mode move="" start=1 work program prev="" prepared=0 staged=0
  case "${1:-}" in
    ''|-h|--help)
      echo "usage: $0 <bundle-dir> [--move] [--prebuilt | --jvm] [--no-start]"
      echo "Default: build locally from the kit, with fallback to the prebuilt binary."
      echo "HISTMERSION_BUILD=local|prebuilt|jvm selects the mode; --prebuilt skips linking."
      echo "--prebuilt takes the bundle's binary as it is; --jvm runs the kit on a JDK."
      echo "--no-start installs config and the service before span correction."
      echo "GPG provenance on: verify the signed binary and plugin set before every start."
      return 0
      ;;
  esac
  src="$(cd "$1" && pwd -P)"; shift
  mode="$(ib_mode "${HISTMERSION_BUILD:-}")"
  for arg; do
    case "$arg" in
      --move) move=1 ;;
      --prebuilt) mode=prebuilt ;;
      --jvm) mode=jvm ;;
      --no-start) start=0 ;;
      *) echo "unknown argument '$arg'" >&2; return 2 ;;
    esac
  done
  if [ "$(hk_record_value "$src/bin/histmersion-server.build" mode)" = jvm ] && [ "$mode" != jvm ]; then
    echo "→ this bundle carries no native server image: it is installed in JVM mode"
    mode=jvm
  fi
  command -v python3 >/dev/null
  case "$platform" in
    macos)
      dest="${HISTMERSION_INSTALL_DIR:-$HOME/Applications/Histmersion}"
      bindir="${HISTMERSION_BIN_DIR:-$HOME/bin}"
      label="${HISTMERSION_SERVICE_LABEL:-com.histmersion.server}"
      service="${HISTMERSION_SERVICE_FILE:-$HOME/Library/LaunchAgents/$label.plist}"
      ;;
    linux)
      dest="${HISTMERSION_INSTALL_DIR:-$HOME/.local/opt/histmersion}"
      bindir="${HISTMERSION_BIN_DIR:-$HOME/.local/bin}"
      label="${HISTMERSION_SERVICE_UNIT:-histmersion.service}"
      service="${HISTMERSION_SERVICE_FILE:-${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/$label}"
      systemctl --user show-environment >/dev/null
      ;;
  esac
  data="$(hk_data_dir)"
  case "$dest" in /*/*) ;; *) echo "install path must be absolute and below a directory" >&2; return 2 ;; esac
  [ "$dest" != "$HOME" ] && [ ! -L "$dest" ] && [ ! -L "$service" ] || return 2
  if [ "$src" != "$dest" ]; then python3 -B "$here/installer_state.py" validate "$HOME" "$dest" "$src"; fi
  for p in bin/histmersion bin/histmersion-server pg/bin/pg_ctl; do
    [ -x "$src/$p" ] || { echo "not a Histmersion bundle: missing $p" >&2; return 2; }
  done
  work="$(mktemp -d)"
  trap cleanup_install EXIT
  if [ "$platform" = macos ]; then
    la_env_prepare "$service" "$work" "$work/env"
  else
    python3 -B "$here/installer_state.py" linux-env "$service" "$work/env"
  fi
  if [ -f "$work/env/HISTMERSION_DATA_DIR" ]; then data="$(cat "$work/env/HISTMERSION_DATA_DIR")"; fi
  export HISTMERSION_DATA_DIR="$data"
  printf '%s' "$data" > "$work/env/HISTMERSION_DATA_DIR"
  local config
  config="$(uc_location "$work/env" "${XDG_CONFIG_HOME:-$HOME/.config}/histmersion")"
  printf '%s' "$config" > "$work/env/HISTMERSION_CONFIG"
  python3 -B "$here/installer_state.py" config "$here/histmersion.conf.template" "$config" "$work/env"
  if [ "$platform" = macos ]; then
    if launchctl print "gui/$(id -u)/$label" >/dev/null 2>&1; then
      launchctl bootout "gui/$(id -u)/$label"
    fi
  elif systemctl --user is-active --quiet "$label"; then
    systemctl --user stop "$label"
  fi
  mkdir -p "$(dirname "$dest")" "$bindir" "$data/logs"
  if [ "$src" != "$dest" ]; then
    local suffix=1
    if [ -e "$dest.old" ] || [ -L "$dest.old" ]; then
      while [ -e "$dest.old.$suffix" ] || [ -L "$dest.old.$suffix" ]; do suffix=$((suffix + 1)); done
      mv "$dest.old" "$dest.old.$suffix"
    fi
    if [ -e "$dest" ]; then mv "$dest" "$dest.old"; prev="$dest.old"; fi
    staged=1
    if [ -n "$move" ]; then mv "$src" "$dest"; else cp -R "$src" "$dest"; fi
  fi
  if ! HISTMERSION_HOME="$dest" ib_build "$dest" "$mode" "$prev"; then
    echo "no server binary to run; restoring the previous bundle" >&2; return 1
  fi
  if [ "$platform" = macos ]; then
    xattr -dr com.apple.quarantine "$dest" 2>/dev/null || true
    if [ -x "$dest/bin/histmersion-signing" ] && [ ! -d "$dest/cli-jvm" ]; then
      HISTMERSION_HOME="$dest" "$dest/bin/histmersion-signing" codesign "$dest/bin/histmersion" com.histmersion.cli
      case "$ib_result" in
        prebuilt|kept) HISTMERSION_HOME="$dest" "$dest/bin/histmersion-signing" codesign "$dest/bin/histmersion-server" com.histmersion.server ;;
      esac
    fi
  fi
  program="$(ib_service_program "$dest")"
  python3 -B "$here/installer_state.py" service "$platform" "$service" "$program" "$dest" "$data" "$work/env" "$label"
  prepared=1
  ln -sf "$dest/bin/histmersion" "$bindir/histmersion"
  if [ -d "$dest/maven" ]; then
    HISTMERSION_INSTALL_DIR="$dest" "$dest/bin/histmersion" plugin repo --m2 >"$data/logs/plugin-repo-m2.log" 2>&1 \
      || echo "plugin repo installation failed; see $data/logs/plugin-repo-m2.log" >&2
  fi
  if [ "$start" = 0 ]; then
    echo "installed without starting; run --correct-spans before enabling $service if required"
    return 0
  fi
  if [ "$platform" = macos ]; then
    launchctl bootstrap "gui/$(id -u)" "$service"
  else
    systemctl --user daemon-reload
    systemctl --user enable --now "$label"
  fi
  local port url
  port=8000
  [ ! -f "$work/env/HISTMERSION_PORT" ] || port="$(cat "$work/env/HISTMERSION_PORT")"
  url="${HISTMERSION_SERVER_URL:-http://127.0.0.1:$port}"
  if HISTMERSION_SERVER_URL="$url" hk_wait_healthy 120; then
    echo "Histmersion is running: $url (logs: $data/logs/server.log)"
  else
    echo "Histmersion did not answer within 2 minutes; see $data/logs/server.log" >&2; return 1
  fi
)
