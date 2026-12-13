#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
pin=4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21
pg="${HISTMERSION_PG_BIN:-$root/runtime/postgres/.pixi/envs/default/bin}"
url="${HISTMERSION_TEST_DB_URL:-jdbc:postgresql://127.0.0.1:55473/histmersion_m8_capture_test}"
tree="$root/target/m8-oracle-master-4bbd94b98"
captures="$root/target/m8-oracle-captures"
patch="$root/scripts/dev/m8-oracle-fixture.patch"

python3 "$root/scripts/dev/m8-oracle-capture.py" preflight --url "$url" --pg "$pg"
[ ! -e "$tree" ] || { echo "M8 capture requires a fresh pinned checkout: target/m8-oracle-master-4bbd94b98" >&2; exit 1; }
[ ! -e "$captures" ] || { echo "M8 capture requires a fresh output: target/m8-oracle-captures" >&2; exit 1; }
python3 "$root/tools/refactor/CopyM8Oracles.py" --check
git -C "$root" worktree add --detach "$tree" "$pin"
git -C "$tree" apply --check "$patch"
git -C "$tree" apply "$patch"
mkdir -p "$captures"
export HISTMERSION_TEST_DB_URL="$url"
export HISTMERSION_TEST_DB_USER=histmersion
export PGUSER=histmersion
export HISTMERSION_PG_BIN="$pg"
export HISTMERSION_PG_BIN_DIR="$pg"
export HISTMERSION_M8_CAPTURE="$root/scripts/dev/m8-oracle-capture.py"
export HISTMERSION_M8_CAPTURE_DIR="$captures"
export HISTMERSION_UPDATE_ORACLE=0

(
  cd "$tree"
  sbt --server -batch 'server/testOnly com.histmersion.server.DataOracleSuite com.histmersion.server.DataTreeOracleSuite; server/testOnly com.histmersion.server.LibraryOracleSuite -- *exchange*; server/testOnly com.histmersion.server.ResearchOracleSuite -- *exchange*; server/testOnly com.histmersion.server.CatalogueOracleSuite; server/testOnly com.histmersion.server.MediaOracleSuite -- *exchange*; core/testOnly com.histmersion.domain.MergePlanOracleSuite'
)
python3 "$root/scripts/dev/m8-oracle-capture.py" finalize --output "$captures" --tree "$tree" --patch "$patch"
python3 "$root/tools/refactor/NormalizeM8Capture.py" --source "$captures" --output "$root/target/m8-oracle-portable"
echo "M8 capture artifacts and provenance: target/m8-oracle-portable"
