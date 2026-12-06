#!/usr/bin/env bash
set -euo pipefail

usage="usage: scripts/dev/library-oracle-fixture.sh [port]"
port="${1:-55473}"
commit=4bbd94b98
root="$(cd "$(dirname "$0")/../.." && pwd)"
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
tree="${HISTMERSION_ORACLE_TREE:-$root/target/oracle-master-$commit}"
suite="modules/server/src/test/scala/com/histmersion/server/LibraryOracleSuite.scala"
resources="$root/modules/library/infra/src/test/resources/oracle/library"
patch="$root/scripts/dev/library-oracle-fixture.patch"

[ -x "$pg/pg_dump" ] || { echo "no pg_dump in $pg: set HISTMERSION_PG_BIN; $usage" >&2; exit 1; }

if [ ! -d "$tree" ]; then
  git -C "$root" worktree add --detach "$tree" "$commit"
fi
git -C "$tree" checkout -- "$suite"
git -C "$tree" apply "$patch"

mkdir -p "$resources"
(
  cd "$tree"
  HISTMERSION_ORACLE_FIXTURE_DIR="$resources" HISTMERSION_PG_BIN="$pg" PGUSER=histmersion \
    HISTMERSION_TEST_DB_URL="jdbc:postgresql://127.0.0.1:$port/histmersion_test" \
    sbt -batch "server/testOnly com.histmersion.server.LibraryOracleSuite -- *citations,*"
)

for answers in sources citations search written referrers; do
  cp "$tree/modules/server/src/test/resources/oracle/library/$answers.txt" "$resources/$answers.txt"
done
echo "written: $resources"
