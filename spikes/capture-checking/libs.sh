#!/usr/bin/env bash
set -u
here="$(cd "$(dirname "$0")" && pwd)"
mode="${1:?usage: libs.sh on|off nulls|nonulls [extra scalac options...]}"
nulls="${2:?usage: libs.sh on|off nulls|nonulls [extra scalac options...]}"
shift 2
flags=(-source:future -deprecation -feature -unchecked -language:strictEquality
  -Werror -Wall -Wunused:all -Wvalue-discard -Wnonunit-statement -Wimplausible-patterns
  -Wsafe-init -Wshadow:all -Wtostring-interpolated -Wrecurse-with-default -Winfer-union
  -Wenum-comment-discard -WunstableInlineAccessors -Wwrong-arrow
  -Xcheck-macros "-Wconf:id=E165:e")
if [ "${E235:-1}" = 1 ]; then flags+=("-Wconf:id=E235:e"); fi
sources=("$here/libs")
if [ "$mode" = on ]; then flags+=(-language:experimental.captureChecking); sources+=("$here/caps"); fi
if [ "$nulls" = nulls ]; then flags+=(-Yexplicit-nulls); fi
opts=()
for f in "${flags[@]}" "$@"; do opts+=(-O "$f"); done
scala-cli compile --server=false --scala "${SCALA:-3.10.1}" \
  --dep com.softwaremill.ox::core:1.0.2 \
  --dep io.github.iltotore::iron:3.4.1 \
  --dep com.github.plokhotnyuk.jsoniter-scala::jsoniter-scala-core:2.43.0 \
  --dep com.kubuszok::kindlings-jsoniter-derivation:0.4.1 \
  --dep com.kubuszok::kindlings-tapir-schema-derivation:0.4.1 \
  --dep com.kubuszok::kindlings-sconfig-derivation:0.4.1 \
  --dep com.kubuszok::kindlings-optics:0.4.1 \
  --dep com.kubuszok::kindlings-iron-integration:0.4.1 \
  --dep org.ekrich::sconfig:2.1.0 \
  --dep com.softwaremill.sttp.tapir::tapir-core:1.14.1 \
  --dep com.softwaremill.sttp.tapir::tapir-jsoniter-scala:1.14.1 \
  --dep com.augustnagro::magnum:2.0.0 \
  --dep io.scalaland::chimney:2.1.1 \
  "${opts[@]}" "${sources[@]}"
