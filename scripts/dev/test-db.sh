#!/usr/bin/env bash
set -euo pipefail

usage="usage: scripts/dev/test-db.sh up|down [port] [directory]"
action="${1:?$usage}"
port="${2:-55432}"
root="$(cd "$(dirname "$0")/../.." && pwd)"
directory="${3:-$root/target/test-db-$port}"
pg="$root/runtime/postgres/.pixi/envs/default/bin"
nondurable="-c fsync=off -c synchronous_commit=off -c full_page_writes=off -c wal_level=minimal -c max_wal_senders=0"
nondurable="$nondurable -c checkpoint_timeout=1d -c max_wal_size=8GB"

case "$action" in
up)
  (cd "$root/runtime/postgres" && pixi install >/dev/null)
  "$pg/pg_ctl" -D "$directory" -m immediate stop >/dev/null 2>&1 || true
  rm -rf "$directory"
  mkdir -p "$(dirname "$directory")"
  "$pg/initdb" -D "$directory" -U histmersion --auth=trust -E UTF8 --locale=C >/dev/null
  "$pg/pg_ctl" -D "$directory" -l "$directory.log" -w \
    -o "-p $port -c listen_addresses=127.0.0.1 -c unix_socket_directories='' -c max_connections=300 $nondurable" \
    start >/dev/null
  "$pg/createdb" -h 127.0.0.1 -p "$port" -U histmersion histmersion_test
  echo "HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:$port/histmersion_test"
  echo "PATH=$pg:$PATH"
  ;;
down)
  "$pg/pg_ctl" -D "$directory" -m fast -w stop >/dev/null 2>&1 || true
  rm -rf "$directory" "$directory.log"
  ;;
*)
  echo "$usage" >&2
  exit 1
  ;;
esac
