#!/usr/bin/env bash
set -euo pipefail

usage="usage: [HISTMERSION_DATA_CHECK_COPY=<name>_test] scripts/dev/data-check.sh <backup.dump> [port] [table ...]"
dump="${1:?$usage}"
port="${2:-55473}"
shift $(($# < 2 ? $# : 2))
tables=("$@")
root="$(cd "$(dirname "$0")/../.." && pwd)"
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
migrations="$root/modules/util/database/infra/src/main/resources/db/migration"
out="$root/target/data-check"
copy="${HISTMERSION_DATA_CHECK_COPY:-histmersion_datacheck_test}"
case "$copy" in
histmersion_datacheck_test) fresh=histmersion_fresh_test ;;
*_test) fresh="${copy%_test}_fresh_test" ;;
*) echo "HISTMERSION_DATA_CHECK_COPY must name a *_test database: $copy" >&2; exit 1 ;;
esac
connect=(-h 127.0.0.1 -p "$port" -U histmersion)

[ -f "$dump" ] || { echo "$usage" >&2; exit 1; }
mkdir -p "$out"

recreate() {
  "$pg/psql" "${connect[@]}" -d postgres -q -v ON_ERROR_STOP=1 \
    -c "DROP DATABASE IF EXISTS $1 WITH (FORCE)" -c "CREATE DATABASE $1"
}

recreate "$copy"
recreate "$fresh"

"$pg/pg_restore" "${connect[@]}" -d "$copy" --schema-only --no-owner --exit-on-error "$dump"
data=(--table=flyway_schema_history)
for table in "${tables[@]}"; do data+=(--table="$table"); done
"$pg/pg_restore" "${connect[@]}" -d "$copy" --data-only --no-owner --disable-triggers --exit-on-error "${data[@]}" "$dump"

history="$("$pg/psql" "${connect[@]}" -d "$copy" -At \
  -c "SELECT string_agg(version, ' ' ORDER BY installed_rank) FROM flyway_schema_history WHERE success")"
chain=""
while read -r migration; do
  version="${migration%%__*}"
  version="${version#V}"
  chain="$chain $version"
  case " $history " in
  *" $version "*)
    "$pg/psql" "${connect[@]}" -d "$fresh" -q -v ON_ERROR_STOP=1 --single-transaction -f "$migrations/$migration" \
      >/dev/null
    ;;
  esac
done < <(cd "$migrations" && ls V*__*.sql | sort -t_ -k1.2n)
echo "history: $history"
echo "chain:  $chain"

schema() {
  "$pg/pg_dump" "${connect[@]}" -d "$1" --schema-only --no-owner --exclude-table=flyway_schema_history |
    grep -v -E '^(--|SET |SELECT pg_catalog.set_config|\\(un)?restrict )' | grep -v '^$'
}

schema "$copy" > "$out/copy.sql"
schema "$fresh" > "$out/fresh.sql"
if diff -u "$out/fresh.sql" "$out/copy.sql" > "$out/schema.diff"; then
  echo "schema: the copy equals a fresh migrate of the versions its history lists"
else
  echo "schema: the copy differs from a fresh migrate of the versions its history lists; see $out/schema.diff"
fi
echo "HISTMERSION_DATA_CHECK_URL=jdbc:postgresql://127.0.0.1:$port/$copy"
