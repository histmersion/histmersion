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

sbt -batch "server/Test/compile; shutdown"
sbt -Dhistmersion.verify.fresh=true -batch "Test/compile; shutdown"

failed=()
for group in server-parts server jvm js; do
  if ! sbt -Dhistmersion.verify.fresh=true -batch "testOnlyIn $group $filter; shutdown"; then
    failed+=("$group")
    sbt -batch shutdown || true
  fi
done
if [ "${#failed[@]}" -gt 0 ]; then
  echo "suites failed in: ${failed[*]}" >&2
  exit 1
fi
