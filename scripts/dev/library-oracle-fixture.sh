#!/usr/bin/env bash
set -euo pipefail

usage="usage: scripts/dev/library-oracle-fixture.sh [port] [library|catalogue]"
port="${1:-55473}"
what="${2:-catalogue}"
commit=4bbd94b98
root="$(cd "$(dirname "$0")/../.." && pwd)"
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
tree="$root/target/oracle-master-$commit"

[ -x "$pg/pg_dump" ] || { echo "no pg_dump in $pg: set HISTMERSION_PG_BIN; $usage" >&2; exit 1; }

case "$what" in
  library)
    resources="$root/modules/library/infra/src/test/resources/oracle/library"
    patch="$root/scripts/dev/library-oracle-fixture.patch"
    suite="com.histmersion.server.LibraryOracleSuite -- *citations,*"
    answers="sources citations search"
    ;;
  catalogue)
    resources="$root/modules/server/src/test/resources/oracle/catalogue"
    patch="$root/scripts/dev/catalogue-oracle-fixture.patch"
    suite='com.histmersion.server.CatalogueOracleSuite -- "*bundle and merge*"'
    answers="data events evidence exchange gazetteer map passages places periods written"
    ;;
  *)
    echo "$usage" >&2
    exit 1
    ;;
esac

if [ ! -d "$tree" ]; then
  git -C "$root" worktree add --detach "$tree" "$commit"
fi
if git -C "$tree" apply --check "$patch" 2>/dev/null; then
  git -C "$tree" apply "$patch"
fi

mkdir -p "$resources"
(
  cd "$tree"
  HISTMERSION_ORACLE_FIXTURE_DIR="$resources" HISTMERSION_PG_BIN="$pg" PGUSER=histmersion \
    HISTMERSION_TEST_DB_URL="jdbc:postgresql://127.0.0.1:$port/histmersion_test" \
    sbt -batch "server/testOnly $suite"
)

for answer in $answers; do
  cp "$tree/modules/server/src/test/resources/oracle/$what/$answer.txt" "$resources/$answer.txt"
done
echo "written: $resources"
