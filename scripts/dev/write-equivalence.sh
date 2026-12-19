#!/usr/bin/env bash
set -euo pipefail

usage="usage: scripts/dev/write-equivalence.sh restore <backup.dump> | master [copy] | next <class-path-file> | compare | drop"
command="${1:?$usage}"
shift
root="$(cd "$(dirname "$0")/../.." && pwd)"
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
port="${HISTMERSION_TEST_DB_PORT:-55473}"
lane="${HISTMERSION_EQUIVALENCE_LANE:-l1write}"
scratch="${HISTMERSION_EQUIVALENCE_DIR:-$root/target/write-equivalence}"
master_server="${HISTMERSION_MASTER_SERVER:-$HOME/Applications/Histmersion/bin/histmersion-server}"
master_port="${HISTMERSION_EQUIVALENCE_MASTER_PORT:-18474}"
next_port="${HISTMERSION_EQUIVALENCE_NEXT_PORT:-18475}"
master_db="histmersion_${lane}_master_test"
next_db="histmersion_${lane}_next_test"
url="jdbc:postgresql://127.0.0.1:$port"
connect=(-h 127.0.0.1 -p "$port" -U histmersion)
nowhere="http://127.0.0.1:9"
compared=(sources source_identifiers findings edges unresolved_edges source_aliases uid_aliases tombstones
  alias_tombstones source_chunks)
restored=(flyway_schema_history instance "${compared[@]}")
volatile="'updated_at','created_at','tsv','uid','origin','at','removed_at','deleted_at','added_date','id','creator'"
services=(CONVERTER_URL PUBLIC_URL SOURCE_URL UI_DOCS_URL SERVER_URL PERIODO_URL MEDIA_WIKIDATA_API MEDIA_COMMONS_API
  MEDIA_OPEN_LIBRARY_URL MEDIA_MET_API MEDIA_CLEVELAND_API MEDIA_AIC_API MEDIA_AIC_IIIF MEDIA_LOC_API
  MEDIA_PLEIADES_API MEDIA_OPEN_CONTEXT_API MEDIA_SMITHSONIAN_API MEDIA_EUROPEANA_API EVENTS_GVP_URL EVENTS_NOAA_URL
  EVENTS_WIKIDATA_SPARQL EVENTS_WIKIDATA_API ACQUIRE_OPENALEX_URL ACQUIRE_CROSSREF_URL ACQUIRE_UNPAYWALL_URL
  ACQUIRE_CORE_URL ACQUIRE_SEMANTIC_SCHOLAR_URL ACQUIRE_EUROPEPMC_URL ACQUIRE_PMC_DATASET_URL ACQUIRE_ZENODO_URL
  ACQUIRE_DATACITE_URL ACQUIRE_DOI_HANDLES_URL ACQUIRE_ARXIV_URL ACQUIRE_ARCHIVE_ORG_URL ACQUIRE_WIKIPEDIA_URL
  ACQUIRE_RETRACTION_WATCH_CSV_URL ACQUIRE_ARXIV_API_URL AGENTS_ANTHROPIC_URL)
isolated=()
for service in "${services[@]}"; do isolated+=("HISTMERSION_$service=$nowhere"); done

[ -x "$pg/psql" ] || { echo "no psql in $pg: set HISTMERSION_PG_BIN; $usage" >&2; exit 1; }

psql_on() {
  "$pg/psql" "${connect[@]}" -d "$1" -q -v ON_ERROR_STOP=1 "${@:2}"
}

case "$command" in
restore)
  dump="${1:?$usage}"
  data=()
  for table in "${restored[@]}"; do data+=(--table="$table"); done
  for db in "$master_db" "$next_db"; do
    psql_on postgres -c "DROP DATABASE IF EXISTS $db WITH (FORCE)" -c "CREATE DATABASE $db"
    "$pg/pg_restore" "${connect[@]}" -d "$db" --schema-only --no-owner --exit-on-error "$dump"
    "$pg/pg_restore" "${connect[@]}" -d "$db" --data-only --no-owner --disable-triggers --exit-on-error "${data[@]}" "$dump"
    psql_on "$db" -At -c "SELECT 'sources', count(*) FROM sources UNION ALL SELECT 'findings', count(*) FROM findings
      UNION ALL SELECT 'edges', count(*) FROM edges UNION ALL SELECT 'chunks', count(*) FROM source_chunks
      UNION ALL SELECT 'aliases', count(*) FROM source_aliases"
  done
  ;;
master)
  copy="${1:-$master_db}"
  home="$scratch/master-home"
  mkdir -p "$home"
  touch "$scratch/master-empty.conf"
  exec env -i HOME="$home" PATH=/usr/bin:/bin TMPDIR="$home" "${isolated[@]}" \
    HISTMERSION_CONFIG="$scratch/master-empty.conf" HISTMERSION_RUNTIME=false HISTMERSION_INIT_AUTO=false \
    HISTMERSION_AGENTS_ENABLED=false HISTMERSION_SPOOL_DIR="$home/originals" HISTMERSION_ACQUIRE_SPOOL_DIR="$home/acquired" HISTMERSION_DB_URL="$url/$copy" HISTMERSION_DB_USER=histmersion \
    HISTMERSION_DB_PASS= HISTMERSION_PORT="$master_port" HISTMERSION_BIND=127.0.0.1 \
    HISTMERSION_DB_INSTANCE_LOCK_SERVER="$master_port" "$master_server"
  ;;
next)
  classes="${1:?$usage}"
  java="${JAVA_HOME:?set JAVA_HOME to the pinned JDK}/bin/java"
  home="$scratch/next-home"
  mkdir -p "$home/config"
  exec env -i HOME="$home" PATH=/usr/bin:/bin TMPDIR="$home" "${isolated[@]}" HISTMERSION_CONFIG="$home/config/histmersion.conf" \
    HISTMERSION_RUNTIME=false HISTMERSION_INIT_AUTO=false HISTMERSION_AGENTS_ENABLED=false \
    HISTMERSION_SPOOL_DIR="$home/originals" HISTMERSION_ACQUIRE_SPOOL_DIR="$home/acquired" HISTMERSION_DB_URL="$url/$next_db" HISTMERSION_DB_USER=histmersion HISTMERSION_DB_PASS= \
    HISTMERSION_PORT="$next_port" HISTMERSION_BIND=127.0.0.1 HISTMERSION_DB_INSTANCE_LOCK_SERVER="$next_port" \
    "$java" -cp "$(paste -sd: - < "$classes")" com.histmersion.server.histmersionServer
  ;;
compare)
  out="$scratch/tables"
  mkdir -p "$out"
  for table in "${compared[@]}"; do
    columns=$(psql_on "$master_db" -At -c "
      SELECT string_agg(CASE WHEN data_type = 'text' AND column_name IN ('ocr_markdown','text','content','body')
                             THEN 'md5(' || quote_ident(column_name) || ') AS ' || quote_ident(column_name)
                             WHEN udt_name = 'geometry' THEN 'ST_AsText(' || quote_ident(column_name) || ')'
                             ELSE quote_ident(column_name) || '::text' END, ', ' ORDER BY ordinal_position)
      FROM information_schema.columns
      WHERE table_schema = 'public' AND table_name = '$table' AND column_name NOT IN ($volatile)
        AND is_generated = 'NEVER'")
    for side in master next; do
      db="histmersion_${lane}_${side}_test"
      psql_on "$db" -At -o "$out/$table.$side.txt" \
        -c "COPY (SELECT * FROM (SELECT $columns FROM $table) x ORDER BY x::text COLLATE \"C\") TO STDOUT"
    done
    if cmp -s "$out/$table.master.txt" "$out/$table.next.txt"; then
      echo "$table: equal ($(wc -l < "$out/$table.master.txt" | tr -d ' ') rows)"
    else
      echo "$table: differ (master $(wc -l < "$out/$table.master.txt" | tr -d ' '), next $(wc -l < "$out/$table.next.txt" | tr -d ' '))"
    fi
  done
  ;;
drop)
  for db in "$master_db" "$next_db"; do psql_on postgres -c "DROP DATABASE IF EXISTS $db WITH (FORCE)"; done
  rm -rf "$scratch"
  ;;
*)
  echo "$usage" >&2
  exit 1
  ;;
esac
