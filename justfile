set dotenv-load := true
set shell := ["bash", "-euo", "pipefail", "-c"]
set positional-arguments := true

default:
    @bash scripts/dev/recipes.sh list

bundle name="dev" native_dir="target/native":
    bash scripts/dev/recipes.sh bundle "$@"

test-db:
    bash scripts/dev/recipes.sh test-db

test-db-down:
    bash scripts/dev/recipes.sh test-db-down

test-it:
    bash scripts/dev/recipes.sh test-it

test-quick *parts:
    bash scripts/dev/recipes.sh test-quick "$@"

test-scripts:
    bash scripts/dev/recipes.sh test-scripts

licences *args:
    bash scripts/dev/recipes.sh licences "$@"

fmt:
    bash scripts/dev/recipes.sh fmt

fmt-check:
    bash scripts/dev/recipes.sh fmt-check

docs-venv:
    bash scripts/dev/recipes.sh docs-venv

docs-build:
    bash scripts/dev/recipes.sh docs-build

docs-serve:
    bash scripts/dev/recipes.sh docs-serve

cli-docs *args:
    bash scripts/dev/recipes.sh cli-docs "$@"

api-docs *args:
    bash scripts/dev/recipes.sh api-docs "$@"

plugin:
    bash scripts/dev/recipes.sh plugin

mcp-json directory=".":
    bash scripts/dev/recipes.sh mcp-json "$@"
