#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd -P)"
venv="$root/docs/.venv"
action="${1:?expected venv, build or serve}"
case "$action" in
  venv|build|serve) ;;
  *) echo "expected venv, build or serve" >&2; exit 2 ;;
esac
if [ "$action" = venv ] || [ ! -x "$venv/bin/zensical" ]; then
  uv venv --python 3.12 --allow-existing "$venv"
  uv pip install --python "$venv/bin/python" -r "$root/docs/requirements.txt"
fi
cd "$root/docs"
case "$action" in
  build) exec "$venv/bin/zensical" build --strict --clean ;;
  serve) exec "$venv/bin/zensical" serve --dev-addr "localhost:${HISTMERSION_DOCS_PORT:-8001}" ;;
esac
