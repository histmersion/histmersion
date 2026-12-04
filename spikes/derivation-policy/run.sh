#!/usr/bin/env bash
set -u
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:?usage: run.sh <log dir> <stored scope>}"
stored="${2:?usage: run.sh <log dir> <stored scope>}"
mkdir -p "$out"
settings=()
for ns in jsoniterDerivation tapirSchemaDerivation sconfigDerivation; do
  settings+=(-O "-Xmacro-settings:$ns.policy.enabled=opt-in")
  settings+=(-O "-Xmacro-settings:$ns.policy.allowedScopes=com.histmersion.api;com.histmersion.config;$stored")
  settings+=(-O "-Xmacro-settings:$ns.policy.optInByImport=false")
done
for case in "$here"/cases/*.scala; do
  name="$(basename "$case" .scala)"
  scala-cli compile --server=false --scala 3.10.2-RC2 \
    --dep com.kubuszok::kindlings-jsoniter-derivation:0.4.1 \
    --dep com.kubuszok::kindlings-tapir-schema-derivation:0.4.1 \
    --dep com.kubuszok::kindlings-sconfig-derivation:0.4.1 \
    --dep org.ekrich::sconfig:2.1.0 \
    "${settings[@]}" "$case" >"$out/$name.log" 2>&1
  echo "$name exit=$?"
done
