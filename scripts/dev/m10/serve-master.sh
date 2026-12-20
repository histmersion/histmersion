#!/usr/bin/env bash
set -euo pipefail

master="${1:?the master-build worktree}"
database="${2:?a *_test database on 127.0.0.1:55473}"
port="${3:?a free port}"
scratch="${4:?a scratch directory}"

case "$database" in
  *_test) ;;
  *) echo "refusing $database: the capture runs only against a *_test copy" >&2; exit 2 ;;
esac

classpath="$(find "$master/target/out" -path '*histmersion-server/classpath.txt' | head -1)"
test -s "$classpath" || { echo "no server class path in $master: run sbt server/writeClasspath there" >&2; exit 2; }

mkdir -p "$scratch/data" "$scratch/spool" "$scratch/acquire-spool" "$scratch/gazetteer" "$scratch/calibre"
rm -f "$scratch/histmersion.conf"
touch "$scratch/histmersion.conf"

cd "$master"
exec env \
  HISTMERSION_RUNTIME=false \
  HISTMERSION_AGENTS_ENABLED=false \
  HISTMERSION_CONFIG="$scratch/histmersion.conf" \
  HISTMERSION_DATA_DIR="$scratch/data" \
  HISTMERSION_SPOOL_DIR="$scratch/spool" \
  HISTMERSION_ACQUIRE_SPOOL_DIR="$scratch/acquire-spool" \
  HISTMERSION_GAZETTEER_DIR="$scratch/gazetteer" \
  HISTMERSION_CALIBRE_LIBRARY_DIR="$scratch/calibre" \
  HISTMERSION_DB_URL="jdbc:postgresql://127.0.0.1:55473/$database" \
  HISTMERSION_DB_USER=histmersion \
  HISTMERSION_PORT="$port" \
  HISTMERSION_PUBLIC_URL="http://127.0.0.1:$port" \
  HISTMERSION_BASEMAP_DIR=modules/web/test/fixtures/basemap \
  HISTMERSION_BASEMAP_TERRAIN_ON_DEMAND=false \
  HISTMERSION_BASEMAP_VECTOR_ON_DEMAND=false \
  HISTMERSION_BASEMAP_BATHYMETRY_ON_DEMAND=false \
  java --sun-misc-unsafe-memory-access=allow -Xss4m -Xmx4g -cp "$(cat "$classpath")" com.histmersion.server.histmersionServer
