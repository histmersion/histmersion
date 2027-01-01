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
sbt -Dhistmersion.verify.fresh=true -batch "testOnly $filter"
