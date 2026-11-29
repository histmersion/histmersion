#!/usr/bin/env bash
set -euo pipefail
versions=target/build-versions.properties
version() {
  [ -f "$versions" ] || { echo "$versions is missing: load the build once (sbt --server -batch about)" >&2; exit 2; }
  local v
  v="$(sed -n "s/^$1=//p" "$versions")"
  [ -n "$v" ] || { echo "$versions has no $1=" >&2; exit 2; }
  printf '%s\n' "$v"
}
if [ "${1:-}" = "--print" ]; then version "$2"; exit 0; fi
scala213="$(version scalafixScala)"
scalafix="$(version scalafix)"
args=("$@")
named=no
for a in "$@"; do [ "$a" = "--scala-version" ] && named=yes; done
[ "$named" = yes ] || args=(--scala-version "$(version scala)" "${args[@]}")
java_opts=()
for o in ${SCALAFIX_JAVA_OPTS:-}; do java_opts+=(--java-opt "$o"); done
exec scala-cli run --server=false -q -S "$scala213" ${java_opts[@]+"${java_opts[@]}"} \
  --dep "ch.epfl.scala:scalafix-cli_${scala213}:${scalafix}" --main-class scalafix.cli.Cli -- "${args[@]}"
