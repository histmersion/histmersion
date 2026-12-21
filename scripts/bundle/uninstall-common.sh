# shellcheck source=kit-common.sh
. "$here/kit-common.sh"

uninstall_bundle() (
  set -euo pipefail
  local platform="$1" purge="${2:-}" dest bindir service label data
  [ "$#" -le 2 ] || return 2
  case "$purge" in ''|--purge) ;; *) echo "usage: $0 [--purge]" >&2; return 2 ;; esac
  if [ "$platform" = macos ]; then
    dest="${HISTMERSION_INSTALL_DIR:-$HOME/Applications/Histmersion}"
    bindir="${HISTMERSION_BIN_DIR:-$HOME/bin}"
    label="${HISTMERSION_SERVICE_LABEL:-com.histmersion.server}"
    service="${HISTMERSION_SERVICE_FILE:-$HOME/Library/LaunchAgents/$label.plist}"
  else
    dest="${HISTMERSION_INSTALL_DIR:-$HOME/.local/opt/histmersion}"
    bindir="${HISTMERSION_BIN_DIR:-$HOME/.local/bin}"
    label="${HISTMERSION_SERVICE_UNIT:-histmersion.service}"
    service="${HISTMERSION_SERVICE_FILE:-${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/$label}"
  fi
  data="$(hk_data_dir)"
  data="$(python3 -B "$here/installer_state.py" data "$platform" "$service" "$data")"
  [ ! -L "$dest" ] && [ ! -L "$service" ] || return 2
  python3 -B "$here/installer_state.py" remove-check "$HOME" "$dest"
  python3 -B "$here/installer_state.py" remove-check "$HOME" "$data"
  if [ "$platform" = macos ]; then
    launchctl bootout "gui/$(id -u)/$label" 2>/dev/null || true
  else
    systemctl --user disable --now "$label" 2>/dev/null || true
  fi
  rm -f "$service"
  if [ -L "$bindir/histmersion" ] && [ "$(readlink "$bindir/histmersion")" = "$dest/bin/histmersion" ]; then
    rm "$bindir/histmersion"
  fi
  if [ "$platform" = linux ]; then systemctl --user daemon-reload; fi
  rm -rf "$dest"
  if [ "$purge" = --purge ]; then rm -rf "$data"; echo "Histmersion and its data removed"
  else echo "Histmersion removed; data kept in $data (config and previous bundles kept)"; fi
)
