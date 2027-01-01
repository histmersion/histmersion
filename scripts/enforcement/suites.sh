#!/usr/bin/env bash
set -euo pipefail

usage="usage: suites.sh all|server|others"
server=('com.histmersion.server.*' 'com.histmersion.domain.catalogue.*' 'com.histmersion.domain.research.*')
case "${1:?$usage}" in
  all) filter='*' ;;
  server) filter="${server[*]}" ;;
  others) filter="* ${server[*]/#/-}" ;;
  *)
    echo "$usage" >&2
    exit 2
    ;;
esac

server_gone() {
  local waited=0
  while [ -e project/target/active.json ] && [ "$waited" -lt 120 ]; do
    sleep 1
    waited=$((waited + 1))
  done
  if [ -e project/target/active.json ]; then
    echo "the previous sbt server did not exit within 120 s; removing its stale project/target/active.json" >&2
    rm -f project/target/active.json
  fi
}

run_sbt() {
  server_gone
  sbt "$@"
}

run_sbt -batch "server/Test/compile; shutdown"
run_sbt -Dhistmersion.verify.fresh=true -batch "Test/compile; shutdown"

failed=()
for group in server-parts server jvm js; do
  if ! run_sbt -Dhistmersion.verify.fresh=true -batch "testOnlyIn $group $filter; shutdown"; then
    failed+=("$group")
    sbt -batch shutdown || true
  fi
done
if [ "${#failed[@]}" -gt 0 ]; then
  echo "suites failed in: ${failed[*]}" >&2
  exit 1
fi
