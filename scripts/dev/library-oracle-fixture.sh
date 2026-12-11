#!/usr/bin/env bash
set -euo pipefail

usage="usage: scripts/dev/library-oracle-fixture.sh [port] [library|catalogue|research]"
port="${1:-55473}"
what="${2:-catalogue}"
commit=4bbd94b98
root="$(cd "$(dirname "$0")/../.." && pwd)"
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
tree="$root/target/oracle-master-$commit"

[ "$port" = 55473 ] || { echo "oracle fixtures are captured only on the test cluster's port 55473; $usage" >&2; exit 1; }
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
  research)
    resources="$root/modules/server/src/test/resources/oracle/research"
    patch="$root/scripts/dev/research-oracle-fixture.patch"
    suite="com.histmersion.server.ResearchOracleSuite com.histmersion.server.ArticleReviewHttpSuite"
    answers="articles lint exchange links"
    ;;
  *)
    echo "$usage" >&2
    exit 1
    ;;
esac

if [ ! -d "$tree" ]; then
  git -C "$root" worktree add --detach "$tree" "$commit"
fi
[ "$(git -C "$tree" rev-parse HEAD)" = "$(git -C "$root" rev-parse "$commit^{commit}")" ] || {
  echo "$tree is not at the pinned master $commit" >&2
  exit 1
}
git -C "$tree" checkout -- .
git -C "$tree" apply "$patch"

mkdir -p "$resources"
if [ "$what" = research ]; then
  previous="$(mktemp -d "$root/target/research-oracle-previous.XXXXXX")"
  for generated in "$resources"/checkpoint-*.sql "$resources"/captures.jsonl "$resources"/review-answers.jsonl \
    "$resources"/capture-provenance.json; do
    [ ! -e "$generated" ] || mv "$generated" "$previous/"
  done
  echo "the previous captures: $previous"
  export HISTMERSION_RESEARCH_CAPTURE="$root/scripts/dev/research-oracle-capture.py"
fi
(
  cd "$tree"
  HISTMERSION_ORACLE_FIXTURE_DIR="$resources" HISTMERSION_PG_BIN="$pg" HISTMERSION_PG_BIN_DIR="$pg" PGUSER=histmersion \
    HISTMERSION_TEST_DB_URL="jdbc:postgresql://127.0.0.1:$port/histmersion_test" \
    sbt --server -batch "server/testOnly $suite"
)

for answer in $answers; do
  cp "$tree/modules/server/src/test/resources/oracle/$what/$answer.txt" "$resources/$answer.txt"
done
if [ "$what" = research ]; then
  python3 "$root/scripts/dev/research-oracle-capture.py" --finalize "$resources" "$tree" \
    "$(git -C "$root" rev-parse "$commit^{commit}")" "$patch"
fi
echo "written: $resources"
