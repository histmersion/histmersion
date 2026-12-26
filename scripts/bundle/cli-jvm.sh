#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=kit-common.sh
. "$here/../libexec/kit-common.sh"

install="$(cd "$here/.." && pwd)"
cli="$install/cli-jvm"
[ -f "$cli/classpath" ] && [ -f "$cli/main-class" ] || hk_die 3 "no JVM CLI at $cli — this is a native bundle's place for bin/histmersion"
version="$(cat "$install/kit/graalvm-version")"
jh="$(hk_find_java "$version")" || hk_die 3 "no JDK ${version%%.*} for the JVM CLI (set HISTMERSION_JAVA_HOME)"
cp=""
while IFS= read -r name; do if [ -n "$name" ]; then cp="$cp${cp:+:}$cli/lib/$name"; fi; done < "$cli/classpath"
opts=()
if [ -n "${HISTMERSION_CLI_JVM_OPTS:-}" ]; then read -r -a opts <<< "$HISTMERSION_CLI_JVM_OPTS"; fi
exec "$jh/bin/java" ${opts[@]+"${opts[@]}"} -cp "$cp" "$(cat "$cli/main-class")" "$@"
